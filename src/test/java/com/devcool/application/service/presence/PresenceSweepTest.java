package com.devcool.application.service.presence;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.common.port.out.JobLockPort;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import com.devcool.domain.presence.port.out.DelayedTaskPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

/** P4-T11: Done when #1–#4 (service half) and #7 (lock use, Valkey down). */
@ExtendWith(MockitoExtension.class)
class PresenceSweepTest {

  private static final String LOCK = "presence-sweep";
  private static final Duration LOCK_AT_MOST = Duration.ofSeconds(60);
  private static final Duration LOCK_AT_LEAST = Duration.ofSeconds(10);
  private static final Duration STALE_AFTER = Duration.ofSeconds(30);
  private static final Duration TTL = Duration.ofSeconds(60);
  private static final Instant AT = Instant.parse("2026-12-07T10:00:00Z");
  private static final DueUser DUE = new DueUser(7L, AT.toEpochMilli());

  @Mock private PresencePort presencePort;
  @Mock private MemberPort memberPort;
  @Mock private ChannelEventPublisher eventPublisher;
  @Mock private UserPort userPort;
  @Mock private DelayedTaskPort timers;
  @Mock private JobLockPort jobLock;
  @Mock private RateLimitPort rateLimitPort;

  private PresenceService service;

  @BeforeEach
  void setUp() {
    service =
        new PresenceService(
            presencePort,
            memberPort,
            eventPublisher,
            userPort,
            timers,
            TransactionOperations.withoutTransaction(),
            Clock.fixed(AT, ZoneOffset.UTC),
            jobLock,
            rateLimitPort);
  }

  // ---- #1 crashed while online ----

  @Test
  void sweep_allConnectionsExpired_savesLastHeartbeatAndPublishesOfflineOnce() {
    holdLock();
    when(presencePort.findDue(anyInt())).thenReturn(List.of(DUE));
    when(presencePort.sweep(DUE, STALE_AFTER)).thenReturn(SweepResult.expired(AT));
    when(memberPort.findSmallChannelIdsOfUser(7L, 50)).thenReturn(List.of(42L));
    Instant lastHeartbeat = AT.minus(TTL);

    service.sweep();

    verify(userPort).updateLastSeen(7L, lastHeartbeat);
    verify(eventPublisher, times(1))
        .publishAfterCommit(PresenceEvent.offline(42L, 7L, lastHeartbeat), null);
  }

  // ---- #2 one connection still live ----

  @Test
  void sweep_aLiveConnectionLeft_publishesNothing() {
    holdLock();
    when(presencePort.findDue(anyInt())).thenReturn(List.of(DUE));
    when(presencePort.sweep(DUE, STALE_AFTER)).thenReturn(SweepResult.none());

    service.sweep();

    verifyNoInteractions(userPort, memberPort, eventPublisher);
  }

  // ---- #3 node died during the grace ----

  @Test
  void sweep_abandonedGrace_savesCloseTimeAndPublishesOffline() {
    holdLock();
    Instant closedAt = AT.minusSeconds(45);
    when(presencePort.findDue(anyInt())).thenReturn(List.of(DUE));
    when(presencePort.sweep(DUE, STALE_AFTER)).thenReturn(SweepResult.abandonedGrace(closedAt));
    when(memberPort.findSmallChannelIdsOfUser(7L, 50)).thenReturn(List.of(42L, 43L));

    service.sweep();

    verify(userPort).updateLastSeen(7L, closedAt);
    verify(eventPublisher).publishAfterCommit(PresenceEvent.offline(42L, 7L, closedAt), null);
    verify(eventPublisher).publishAfterCommit(PresenceEvent.offline(43L, 7L, closedAt), null);
  }

  // ---- #4 nothing due ----

  @Test
  void sweep_nothingDue_sweepsNobody() {
    holdLock();
    when(presencePort.findDue(anyInt())).thenReturn(List.of());

    service.sweep();

    verify(presencePort, never()).sweep(any(), any());
    verifyNoInteractions(userPort, eventPublisher);
  }

  @Test
  void sweep_oneUserFails_theOthersAreStillSwept() {
    holdLock();
    DueUser other = new DueUser(8L, AT.toEpochMilli());
    when(presencePort.findDue(anyInt())).thenReturn(List.of(DUE, other));
    when(presencePort.sweep(DUE, STALE_AFTER))
        .thenThrow(new ServiceUnavailableException("down", null));
    when(presencePort.sweep(other, STALE_AFTER)).thenReturn(SweepResult.expired(AT));

    service.sweep();

    verify(userPort).updateLastSeen(8L, AT.minus(TTL));
  }

  // ---- #7 lock and Valkey down ----

  @Test
  void sweep_lockHeldByAnotherTask_skips() {
    when(jobLock.tryAcquire(LOCK, LOCK_AT_MOST)).thenReturn(Optional.empty());

    service.sweep();

    verifyNoInteractions(presencePort);
  }

  @Test
  void sweep_releasesTheLockHeldForAtLeastTenSeconds() {
    holdLock();
    when(presencePort.findDue(anyInt())).thenReturn(List.of());

    service.sweep();

    verify(jobLock).release(LOCK, "token", LOCK_AT_LEAST);
  }

  @Test
  void sweep_valkeyDownOnTheLock_logsAndSkips() {
    when(jobLock.tryAcquire(LOCK, LOCK_AT_MOST))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(service::sweep).doesNotThrowAnyException();
    verifyNoInteractions(presencePort);
  }

  @Test
  void sweep_valkeyDownOnFindDue_releasesTheLockAndDoesNotThrow() {
    holdLock();
    when(presencePort.findDue(anyInt())).thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(service::sweep).doesNotThrowAnyException();
    verify(jobLock).release(eq(LOCK), eq("token"), any());
  }

  // ---- review #2: drain the backlog in one run ----

  @Test
  void sweep_fullBatch_fetchesTheNextUntilAShortOne() {
    holdLock();
    when(presencePort.findDue(100)).thenReturn(users(100), List.of(DUE));
    when(presencePort.sweep(any(), eq(STALE_AFTER))).thenReturn(SweepResult.none());

    service.sweep();

    verify(presencePort, times(2)).findDue(100);
    verify(presencePort, times(101)).sweep(any(), eq(STALE_AFTER));
    verify(jobLock).release(LOCK, "token", LOCK_AT_LEAST);
  }

  @Test
  void sweep_fullBatchAllFailing_stopsAfterIt() {
    holdLock();
    when(presencePort.findDue(100)).thenReturn(users(100));
    when(presencePort.sweep(any(), eq(STALE_AFTER)))
        .thenThrow(new ServiceUnavailableException("down", null));

    service.sweep();

    verify(presencePort, times(1)).findDue(100);
  }

  @Test
  void sweep_pastTheTimeBudget_stopsFetching() {
    Clock clock = mock(Clock.class);
    when(clock.instant()).thenReturn(AT, AT.plusSeconds(31));
    service =
        new PresenceService(
            presencePort,
            memberPort,
            eventPublisher,
            userPort,
            timers,
            TransactionOperations.withoutTransaction(),
            clock,
            jobLock,
            rateLimitPort);
    holdLock();
    when(presencePort.findDue(100)).thenReturn(users(100));
    when(presencePort.sweep(any(), eq(STALE_AFTER))).thenReturn(SweepResult.none());

    service.sweep();

    verify(presencePort, times(1)).findDue(100);
  }

  private void holdLock() {
    when(jobLock.tryAcquire(LOCK, LOCK_AT_MOST)).thenReturn(Optional.of("token"));
  }

  private static List<DueUser> users(int count) {
    return LongStream.rangeClosed(1_000, 999 + count)
        .mapToObj(id -> new DueUser(id, AT.toEpochMilli()))
        .toList();
  }
}
