package com.devcool.adapters.in.websocket.handler.v2;

import com.devcool.adapters.in.websocket.dto.v2.ClientEnvelope;
import com.devcool.adapters.in.websocket.dto.v2.EmptyPayload;
import com.devcool.adapters.in.websocket.dto.v2.ServerEnvelope;
import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

/** {@code PING} → budget → {@code PONG} with the same reqId (P4-T03, P4-T13). */
@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PingHandler implements FrameHandler<EmptyPayload> {

  private final FrameWriter writer;
  private final PingUseCase ping;
  private final PresenceUseCase presence;

  @Override
  public String type() {
    return "PING";
  }

  @Override
  public Class<EmptyPayload> payloadType() {
    return EmptyPayload.class;
  }

  @Override
  public void handle(WebSocketSession session, ClientEnvelope frame, EmptyPayload payload)
      throws IOException {
    Long userId = AuthHandshakeInterceptor.userIdOf(session);
    // Over budget throws: the dispatcher NACKs RATE_LIMITED and nothing below runs.
    ping.ping(userId, session.getId());
    writer.send(session, ServerEnvelope.pong(frame.reqId()));
    // After the PONG: liveness must not wait on Valkey (P4-T10).
    presence.heartbeat(userId, session.getId());
  }
}
