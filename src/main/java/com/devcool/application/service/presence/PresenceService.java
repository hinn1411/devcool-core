package com.devcool.application.service.presence;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.common.port.out.JobLockPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.port.in.PresenceSweepUseCase;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import com.devcool.domain.presence.port.out.DelayedTaskPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/** Online/offline across nodes (03 §7, P4-T10). */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PresenceService implements PresenceUseCase, PresenceSweepUseCase {

  private static final Logger log = LoggerFactory.getLogger(PresenceService.class);

  /** Client pings every 25 s. */
  static final Duration CONNECTION_TTL = Duration.ofSeconds(60);

  /** Bigger channels pull (03 §7). */
  static final int PUSH_MAX_MEMBERS = 50;

  /** A reload or network blip stays silent. */
  static final Duration OFFLINE_GRACE = Duration.ofSeconds(10);

  private final PresencePort presencePort;
  private final MemberPort memberPort;
  private final ChannelEventPublisher eventPublisher;
  private final UserPort userPort;
  private final DelayedTaskPort delayedTasks;
  private final TransactionOperations transactions;
  private final Clock clock;
  private final JobLockPort jobLock;

  @Override
  public void connected(Long userId, String connectionId) {
    touch(userId, connectionId);
  }

  @Override
  public void heartbeat(Long userId, String connectionId) {
    touch(userId, connectionId);
  }

  /** A last close starts the grace with a fresh token; only the current token confirms offline. */
  @Override
  public void disconnected(Long userId, String connectionId) {
    Instant closedAt = clock.instant();
    String offlineToken = UUID.randomUUID().toString();
    try {
      if (presencePort.removeConnection(userId, connectionId, offlineToken)) {
        delayedTasks.schedule(OFFLINE_GRACE, () -> graceExpired(userId, offlineToken, closedAt));
      }
    } catch (RuntimeException ex) {
      log.warn("Presence of user {} not updated on close of {}", userId, connectionId, ex);
    }
  }

  @Override
  public void sweep() {
    throw new UnsupportedOperationException();
  }

  /** Never throws: an outage only makes presence stale (03 §11). */
  private void touch(Long userId, String connectionId) {
    try {
      if (presencePort.touchConnection(userId, connectionId, CONNECTION_TTL)) {
        pushToSmallChannels(
            userId, channelId -> PresenceEvent.online(channelId, userId), connectionId);
      }
    } catch (RuntimeException ex) {
      log.warn("Presence of user {} not updated for {}", userId, connectionId, ex);
    }
  }

  private void graceExpired(Long userId, String offlineToken, Instant lastSeen) {
    try {
      if (presencePort.confirmOffline(userId, offlineToken)) {
        persistLastSeen(userId, lastSeen);
        pushToSmallChannels(
            userId, channelId -> PresenceEvent.offline(channelId, userId, lastSeen), null);
      }
    } catch (RuntimeException ex) {
      log.warn("Offline of user {} not published", userId, ex);
    }
  }

  /** The token is spent: a failed write must not also cost the offline push. */
  private void persistLastSeen(Long userId, Instant lastSeen) {
    try {
      transactions.executeWithoutResult(status -> userPort.updateLastSeen(userId, lastSeen));
    } catch (RuntimeException ex) {
      log.warn("last_seen_at of user {} not saved", userId, ex);
    }
  }

  private void pushToSmallChannels(
      Long userId, Function<Long, PresenceEvent> eventFor, String originConnectionId) {
    for (Long channelId : memberPort.findSmallChannelIdsOfUser(userId, PUSH_MAX_MEMBERS)) {
      eventPublisher.publishAfterCommit(eventFor.apply(channelId), originConnectionId);
    }
  }
}
