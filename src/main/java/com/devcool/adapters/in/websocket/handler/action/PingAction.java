package com.devcool.adapters.in.websocket.handler.action;

import com.devcool.adapters.in.websocket.dto.ClientFrame;
import com.devcool.adapters.in.websocket.dto.FrameType;
import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PingAction implements FrameAction {

  private final FrameWriter writer;
  private final PingUseCase ping;
  private final PresenceUseCase presence;

  @Override
  public FrameType type() {
    return FrameType.PING;
  }

  @Override
  public void handle(WebSocketSession session, ClientFrame frame) throws IOException {
    // Same budget as v2: over it, ChatHandler answers ERROR.
    ping.ping(session.getId());
    writer.ack(session, frame.clientMsgId(), "PONG");
    // After the PONG: liveness must not wait on Valkey (P4-T10).
    presence.heartbeat(AuthHandshakeInterceptor.userIdOf(session), session.getId());
  }
}
