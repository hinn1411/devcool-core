package com.devcool.application.service.presence;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import com.devcool.domain.presence.port.out.PresencePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Online/offline across nodes (03 §7, P4-T10). */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PresenceService implements PresenceUseCase {

  /** A connection stays live this long without a PING (the client pings every 25 s). */
  static final Duration CONNECTION_TTL = Duration.ofSeconds(60);

  /** Presence is pushed only to channels this small; bigger ones pull (03 §7). */
  static final int PUSH_MAX_MEMBERS = 50;

  private final PresencePort presencePort;
  private final MemberPort memberPort;
  private final ChannelEventPublisher eventPublisher;

  @Override
  public void connected(Long userId, String connectionId) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void heartbeat(Long userId, String connectionId) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void disconnected(Long userId, String connectionId) {
    throw new UnsupportedOperationException();
  }
}
