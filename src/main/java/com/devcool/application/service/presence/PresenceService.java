package com.devcool.application.service.presence;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.JobLockPort;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.model.ConnectionCap;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import com.devcool.domain.presence.port.in.PresenceSweepUseCase;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import com.devcool.domain.presence.port.out.DelayedTaskPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

  /** A pending this old lost its timer with its node. */
  static final Duration ABANDONED_GRACE_AFTER = OFFLINE_GRACE.plusSeconds(20);

  static final String SWEEP_LOCK = "presence-sweep";

  /** Expiry of a crashed sweeper's lock. */
  static final Duration SWEEP_LOCK_AT_MOST = Duration.ofSeconds(60);

  /** A fast run still blocks the 15 s interval on other tasks. */
  static final Duration SWEEP_LOCK_AT_LEAST = Duration.ofSeconds(10);

  /** Well inside the lock's expiry, so no second task joins mid-run. */
  static final Duration SWEEP_BUDGET = Duration.ofSeconds(30);

  static final int SWEEP_BATCH = 100;

  private final PresencePort presencePort;
  private final MemberPort memberPort;
  private final ChannelEventPublisher eventPublisher;
  private final UserPort userPort;
  private final DelayedTaskPort delayedTasks;
  private final TransactionOperations transactions;
  private final Clock clock;
  private final JobLockPort jobLock;
  private final RateLimitPort rateLimitPort;

  @Override
  public boolean connected(Long userId, String connectionId) {
    ConnectOutcome outcome;
    try {
      outcome =
          presencePort.addConnection(userId, connectionId, CONNECTION_TTL, ConnectionCap.MAX_LIVE);
    } catch (RuntimeException ex) {
      // Fail open: without the store no new ticket is redeemed anyway.
      log.warn("Presence of user {} not updated for {}", userId, connectionId, ex);
      return true;
    }
    if (outcome == ConnectOutcome.REFUSED) {
      return false;
    }
    if (outcome == ConnectOutcome.ONLINE) {
      announceOnline(userId, connectionId);
    }
    return true;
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

  /** The lock only saves work: each user's sweep is one atomic script. Never throws. */
  @Override
  public void sweep() {
    Optional<String> token;
    try {
      token = jobLock.tryAcquire(SWEEP_LOCK, SWEEP_LOCK_AT_MOST);
    } catch (RuntimeException ex) {
      log.warn("Presence sweep skipped: lock unavailable", ex);
      return;
    }
    if (token.isEmpty()) {
      return;
    }
    try {
      drainDue();
    } catch (RuntimeException ex) {
      log.warn("Presence sweep failed", ex);
    } finally {
      releaseSweepLock(token.get());
    }
  }

  /** Never throws: an outage only makes presence stale (03 §11). */
  private void touch(Long userId, String connectionId) {
    boolean becameOnline;
    try {
      becameOnline = presencePort.touchConnection(userId, connectionId, CONNECTION_TTL);
    } catch (RuntimeException ex) {
      log.warn("Presence of user {} not updated for {}", userId, connectionId, ex);
      return;
    }
    if (becameOnline) {
      announceOnline(userId, connectionId);
    }
  }

  /** Budgeted per user, so a flapping link can't fan out; offline never is (stale = offline). */
  private void announceOnline(Long userId, String connectionId) {
    try {
      if (rateLimitPort
          .tryAcquire(RateLimitPolicy.PRESENCE_ONLINE, String.valueOf(userId))
          .isPresent()) {
        return;
      }
      pushToSmallChannels(
          userId, channelId -> PresenceEvent.online(channelId, userId), connectionId);
    } catch (RuntimeException ex) {
      log.warn("Online of user {} not published", userId, ex);
    }
  }

  private void graceExpired(Long userId, String offlineToken, Instant lastSeen) {
    try {
      if (presencePort.confirmOffline(userId, offlineToken)) {
        announceOffline(userId, lastSeen);
      }
    } catch (RuntimeException ex) {
      log.warn("Offline of user {} not published", userId, ex);
    }
  }

  /** Batches until a short one, the budget runs out, or a batch makes no progress. */
  private void drainDue() {
    Instant deadline = clock.instant().plus(SWEEP_BUDGET);
    List<DueUser> batch;
    int swept;
    do {
      batch = presencePort.findDue(SWEEP_BATCH);
      swept = 0;
      for (DueUser user : batch) {
        if (sweepOne(user)) {
          swept++;
        }
      }
    } while (batch.size() == SWEEP_BATCH && swept > 0 && clock.instant().isBefore(deadline));
  }

  /** One user's failure doesn't stop the batch; false if it failed. */
  private boolean sweepOne(DueUser user) {
    try {
      SweepResult result = presencePort.sweep(user, ABANDONED_GRACE_AFTER);
      switch (result.outcome()) {
        case EXPIRED -> announceOffline(user.userId(), result.at().minus(CONNECTION_TTL));
        case ABANDONED_GRACE -> announceOffline(user.userId(), result.at());
        case NONE -> {}
      }
      return true;
    } catch (RuntimeException ex) {
      log.warn("Presence sweep of user {} failed", user.userId(), ex);
      return false;
    }
  }

  private void releaseSweepLock(String token) {
    try {
      jobLock.release(SWEEP_LOCK, token, SWEEP_LOCK_AT_LEAST);
    } catch (RuntimeException ex) {
      log.warn("Presence sweep lock not released; it expires on its own", ex);
    }
  }

  private void announceOffline(Long userId, Instant lastSeen) {
    persistLastSeen(userId, lastSeen);
    pushToSmallChannels(
        userId, channelId -> PresenceEvent.offline(channelId, userId, lastSeen), null);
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
