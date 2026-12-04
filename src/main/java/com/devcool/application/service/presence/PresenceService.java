package com.devcool.application.service.presence;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import com.devcool.domain.presence.port.out.DelayedTaskPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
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
public class PresenceService implements PresenceUseCase {

  private static final Logger log = LoggerFactory.getLogger(PresenceService.class);

  /** A connection stays live this long without a PING (the client pings every 25 s). */
  static final Duration CONNECTION_TTL = Duration.ofSeconds(60);

  /** Presence is pushed only to channels this small; bigger ones pull (03 §7). */
  static final int PUSH_MAX_MEMBERS = 50;

  private final PresencePort presencePort;
  private final MemberPort memberPort;
  private final ChannelEventPublisher eventPublisher;
  private final UserPort userPort;
  private final DelayedTaskPort delayedTasks;
  private final TransactionOperations transactions;
  private final Clock clock;

  @Override
  public void connected(Long userId, String connectionId) {
    touch(userId, connectionId);
  }

  @Override
  public void heartbeat(Long userId, String connectionId) {
    touch(userId, connectionId);
  }

  @Override
  public void disconnected(Long userId, String connectionId) {
    try {
      presencePort.removeConnection(userId, connectionId, UUID.randomUUID().toString());
    } catch (RuntimeException ex) {
      log.warn("Presence of user {} not updated on close of {}", userId, connectionId, ex);
    }
  }

  /** Never throws: Valkey or the DB being down only makes presence stale (03 §11). */
  private void touch(Long userId, String connectionId) {
    try {
      if (presencePort.touchConnection(userId, connectionId, CONNECTION_TTL)) {
        for (Long channelId : memberPort.findSmallChannelIdsOfUser(userId, PUSH_MAX_MEMBERS)) {
          eventPublisher.publishAfterCommit(PresenceEvent.online(channelId, userId), connectionId);
        }
      }
    } catch (RuntimeException ex) {
      log.warn("Presence of user {} not updated for {}", userId, connectionId, ex);
    }
  }
}
