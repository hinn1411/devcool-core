package com.devcool.application.service.presence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.common.port.out.JobLockPort;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.port.out.DelayedTaskPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * P4-T10 slices B and C: Done when #1, #2, #3, #4 and #5 (service half), #7. P4-T13b: #2 (online
 * budget), #4 (cap at connect), #6 (fail open).
 */
@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

  private static final Long USER = 7L;
  private static final String CONN = "conn-1";
  private static final Duration TTL = Duration.ofSeconds(60);
  private static final Duration GRACE = Duration.ofSeconds(10);
  private static final int CAP = 10;
  private static final Instant CLOSED_AT = Instant.parse("2026-12-04T10:00:00Z");

  @Mock private PresencePort presencePort;
  @Mock private MemberPort memberPort;
  @Mock private ChannelEventPublisher eventPublisher;
  @Mock private UserPort userPort;
  @Mock private JobLockPort jobLock;
  @Mock private RateLimitPort rateLimitPort;

  private final ManualTimers timers = new ManualTimers();
  private final TrackingTransactions transactions = new TrackingTransactions();
  private final MovableClock clock = new MovableClock(CLOSED_AT);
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
            transactions,
            clock,
            jobLock,
            rateLimitPort);
  }

  // ---- #1 online push to small channels ----

  @Test
  void connected_firstConnection_publishesOnlineToEachSmallChannel() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L, 43L));

    service.connected(USER, CONN);

    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(42L, USER), CONN);
    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(43L, USER), CONN);
  }

  // ---- #2 second tab / one of two closes ----

  @Test
  void connected_notFirst_publishesNothing() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.LIVE);

    service.connected(USER, CONN);

    verifyNoInteractions(memberPort, eventPublisher);
  }

  @Test
  void disconnected_oneOfTwo_publishesNothingAndStartsNoGrace() {
    when(presencePort.removeConnection(eq(USER), eq(CONN), anyString())).thenReturn(false);

    service.disconnected(USER, CONN);

    assertThat(timers.delays).isEmpty();
    verifyNoInteractions(memberPort, eventPublisher);
  }

  // ---- #3 last close + 10 s grace ----

  @Test
  void disconnected_lastConnection_startsTenSecondGraceAndPublishesNothingYet() {
    when(presencePort.removeConnection(eq(USER), eq(CONN), anyString())).thenReturn(true);

    service.disconnected(USER, CONN);

    assertThat(timers.delays).containsExactly(GRACE);
    verifyNoInteractions(eventPublisher, userPort);
  }

  @Test
  void graceExpired_persistsLastSeenAtCloseAndPublishesOfflineOnce() {
    String token = closeLastConnection();
    when(presencePort.confirmOffline(USER, token)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L, 43L));
    AtomicBoolean writtenInTransaction = new AtomicBoolean();
    when(userPort.updateLastSeen(USER, CLOSED_AT))
        .thenAnswer(
            inv -> {
              writtenInTransaction.set(transactions.active);
              return true;
            });

    clock.advance(GRACE);
    timers.fireAll();

    verify(userPort, times(1)).updateLastSeen(USER, CLOSED_AT);
    assertThat(writtenInTransaction).as("@Modifying update needs a transaction").isTrue();
    verify(eventPublisher, times(1))
        .publishAfterCommit(PresenceEvent.offline(42L, USER, CLOSED_AT), null);
    verify(eventPublisher, times(1))
        .publishAfterCommit(PresenceEvent.offline(43L, USER, CLOSED_AT), null);
  }

  @Test
  void reconnectWithinGrace_publishesNothing() {
    String token = closeLastConnection();
    when(presencePort.addConnection(USER, "conn-2", TTL, CAP))
        .thenReturn(ConnectOutcome.LIVE); // cancels pending
    when(presencePort.confirmOffline(USER, token)).thenReturn(false);

    service.connected(USER, "conn-2");
    timers.fireAll();

    verifyNoInteractions(eventPublisher, userPort);
  }

  // ---- #4 token fencing ----

  @Test
  void eachLastClose_firesItsOwnFreshToken() {
    when(presencePort.removeConnection(eq(USER), anyString(), anyString())).thenReturn(true);

    service.disconnected(USER, "n1");
    service.disconnected(USER, "n2");
    timers.fireAll();

    ArgumentCaptor<String> removed = ArgumentCaptor.forClass(String.class);
    verify(presencePort, times(2)).removeConnection(eq(USER), anyString(), removed.capture());
    ArgumentCaptor<String> confirmed = ArgumentCaptor.forClass(String.class);
    verify(presencePort, times(2)).confirmOffline(eq(USER), confirmed.capture());
    assertThat(removed.getAllValues()).doesNotHaveDuplicates();
    assertThat(confirmed.getAllValues()).isEqualTo(removed.getAllValues());
  }

  @Test
  void graceExpired_staleToken_publishesNothing() {
    String token = closeLastConnection();
    when(presencePort.confirmOffline(USER, token)).thenReturn(false);

    timers.fireAll();

    verify(userPort, never()).updateLastSeen(anyLong(), any());
    verifyNoInteractions(eventPublisher);
  }

  // ---- #5 heartbeat ----

  @Test
  void heartbeat_refreshesWithTheTtl_underTheCap() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.LIVE);

    assertThat(service.heartbeat(USER, CONN)).isTrue();
    verifyNoInteractions(eventPublisher);
  }

  /** #1 (review): a connection that expired while others took its slot is not re-added. */
  @Test
  void heartbeat_ofAnExpiredConnectionAtTheCap_isRefused_andPublishesNothing() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.REFUSED);

    assertThat(service.heartbeat(USER, CONN)).isFalse();
    verifyNoInteractions(eventPublisher, rateLimitPort);
  }

  @Test
  void heartbeat_revivingAnExpiredUser_publishesOnline() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L));

    service.heartbeat(USER, CONN);

    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(42L, USER), CONN);
  }

  // ---- #7 Valkey or DB down: degrade, never throw ----

  @Test
  void connected_valkeyDown_doesNotThrow() {
    when(presencePort.addConnection(anyLong(), anyString(), any(), anyInt()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(() -> service.connected(USER, CONN)).doesNotThrowAnyException();
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void heartbeat_valkeyDown_keepsTheSocket() {
    when(presencePort.addConnection(anyLong(), anyString(), any(), anyInt()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThat(service.heartbeat(USER, CONN)).isTrue();
  }

  @Test
  void disconnected_valkeyDown_doesNotThrowAndStartsNoGrace() {
    when(presencePort.removeConnection(anyLong(), anyString(), anyString()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(() -> service.disconnected(USER, CONN)).doesNotThrowAnyException();
    assertThat(timers.delays).isEmpty();
  }

  @Test
  void graceExpired_valkeyDown_doesNotThrow() {
    String token = closeLastConnection();
    when(presencePort.confirmOffline(USER, token))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(timers::fireAll).doesNotThrowAnyException();
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void graceExpired_lastSeenWriteFails_stillPublishesOffline() {
    String token = closeLastConnection();
    when(presencePort.confirmOffline(USER, token)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L));
    when(userPort.updateLastSeen(anyLong(), any())).thenThrow(new IllegalStateException("db"));

    assertThatCode(timers::fireAll).doesNotThrowAnyException();
    verify(eventPublisher).publishAfterCommit(PresenceEvent.offline(42L, USER, CLOSED_AT), null);
  }

  @Test
  void connected_memberLookupFails_doesNotThrow() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(memberPort.findSmallChannelIdsOfUser(anyLong(), anyInt()))
        .thenThrow(new IllegalStateException("db down"));

    assertThatCode(() -> service.connected(USER, CONN)).doesNotThrowAnyException();
    verifyNoInteractions(eventPublisher);
  }

  // ---- P4-T13b #4 connection cap, atomic in the store ----

  @Test
  void connected_atTheCap_isRefused_andPublishesNothing() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.REFUSED);

    assertThat(service.connected(USER, CONN)).isFalse();
    verifyNoInteractions(memberPort, eventPublisher, rateLimitPort);
  }

  @Test
  void connected_underTheCap_isAccepted() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.LIVE);

    assertThat(service.connected(USER, CONN)).isTrue();
  }

  /** P4-T13b #6: fail open; the store being down already blocks new tickets anyway. */
  @Test
  void connected_storeDown_isAccepted() {
    when(presencePort.addConnection(anyLong(), anyString(), any(), anyInt()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThat(service.connected(USER, CONN)).isTrue();
  }

  // ---- P4-T13b #2 online push budget per user ----

  @Test
  void onlinePush_takesThePresenceBudgetOfTheUser() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L));

    service.connected(USER, CONN);

    verify(rateLimitPort).tryAcquire(RateLimitPolicy.PRESENCE_ONLINE, "7");
    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(42L, USER), CONN);
  }

  @Test
  void onlinePush_overBudget_isSkipped_butTheConnectionIsTracked() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(rateLimitPort.tryAcquire(RateLimitPolicy.PRESENCE_ONLINE, "7"))
        .thenReturn(Optional.of(Duration.ofSeconds(30)));

    assertThat(service.connected(USER, CONN)).isTrue();
    verify(presencePort).addConnection(USER, CONN, TTL, CAP);
    verifyNoInteractions(memberPort, eventPublisher);
  }

  @Test
  void heartbeatBackOnline_overBudget_publishesNothing() {
    when(presencePort.addConnection(USER, CONN, TTL, CAP)).thenReturn(ConnectOutcome.ONLINE);
    when(rateLimitPort.tryAcquire(RateLimitPolicy.PRESENCE_ONLINE, "7"))
        .thenReturn(Optional.of(Duration.ofSeconds(30)));

    service.heartbeat(USER, CONN);

    verifyNoInteractions(memberPort, eventPublisher);
  }

  /** Regression pin (passes before Green too): stale state must err toward offline. */
  @Test
  void offlinePush_isNeverBudgeted() {
    String token = closeLastConnection();
    when(presencePort.confirmOffline(USER, token)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L));

    timers.fireAll();

    verify(eventPublisher).publishAfterCommit(PresenceEvent.offline(42L, USER, CLOSED_AT), null);
    verifyNoInteractions(rateLimitPort);
  }

  /** Closes the user's last connection and returns the offline token the service chose. */
  private String closeLastConnection() {
    when(presencePort.removeConnection(eq(USER), eq(CONN), anyString())).thenReturn(true);
    service.disconnected(USER, CONN);
    ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
    verify(presencePort).removeConnection(eq(USER), eq(CONN), token.capture());
    return token.getValue();
  }

  /** Records timers; the test fires them, so nothing waits on a real clock. */
  private static final class ManualTimers implements DelayedTaskPort {
    final List<Duration> delays = new ArrayList<>();
    private final List<Runnable> tasks = new ArrayList<>();

    @Override
    public void schedule(Duration delay, Runnable task) {
      delays.add(delay);
      tasks.add(task);
    }

    void fireAll() {
      List<Runnable> due = List.copyOf(tasks);
      tasks.clear();
      due.forEach(Runnable::run);
    }
  }

  private static final class TrackingTransactions implements TransactionOperations {
    boolean active;

    @Override
    public <T> T execute(TransactionCallback<T> action) {
      TransactionStatus status = new SimpleTransactionStatus();
      active = true;
      try {
        return action.doInTransaction(status);
      } finally {
        active = false;
      }
    }
  }

  private static final class MovableClock extends Clock {
    private Instant now;

    MovableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration by) {
      now = now.plus(by);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
