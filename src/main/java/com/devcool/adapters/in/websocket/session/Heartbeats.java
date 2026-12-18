package com.devcool.adapters.in.websocket.session;

import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.domain.presence.model.ConnectionCap;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

/** A socket counts toward the cap only while it PINGs, so one that stops PINGing is closed. */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class Heartbeats {

  private static final String LAST_BEAT = "devcool.lastHeartbeatMillis";

  private final PresenceUseCase presence;
  private final Clock clock;

  public Heartbeats(PresenceUseCase presence, Clock clock) {
    this.presence = presence;
    this.clock = clock;
  }

  /** On an accepted socket. */
  public void start(WebSocketSession session) {
    session.getAttributes().put(LAST_BEAT, clock.millis());
  }

  /** After the PONG. Over the cap → close 1008. */
  public void beat(WebSocketSession session) throws IOException {
    if (presence.heartbeat(AuthHandshakeInterceptor.userIdOf(session), session.getId())) {
      start(session);
    } else {
      session.close(CloseCodes.TOO_MANY_CONNECTIONS);
    }
  }

  /** No PING for longer than presence keeps the socket live. */
  public boolean missed(WebSocketSession session) {
    return session.getAttributes().get(LAST_BEAT) instanceof Long last
        && clock.millis() - last > ConnectionCap.LIVE_TTL.toMillis();
  }
}
