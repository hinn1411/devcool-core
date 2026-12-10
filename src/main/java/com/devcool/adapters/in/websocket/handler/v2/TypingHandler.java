package com.devcool.adapters.in.websocket.handler.v2;

import com.devcool.adapters.in.websocket.dto.v2.ClientEnvelope;
import com.devcool.adapters.in.websocket.dto.v2.EmptyPayload;
import com.devcool.adapters.in.websocket.dto.v2.ServerEnvelope;
import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.TypingUseCase;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

/** v2 {@code TYPING}: fire-and-forget without a reqId, ACK/NACK with one (P4-T12). */
@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class TypingHandler implements FrameHandler<EmptyPayload> {

  private final FrameWriter writer;
  private final TypingUseCase typingUseCase;

  @Override
  public String type() {
    return "TYPING";
  }

  @Override
  public Class<EmptyPayload> payloadType() {
    return EmptyPayload.class;
  }

  @Override
  public boolean requiresReqId() {
    return false;
  }

  @Override
  public void handle(WebSocketSession session, ClientEnvelope frame, EmptyPayload payload)
      throws IOException {
    typingUseCase.typing(
        new TypingCommand(
            session.getId(),
            ChannelIds.require(frame),
            AuthHandshakeInterceptor.userIdOf(session)));
    // Blank counts as missing, as in the dispatcher.
    if (Objects.nonNull(frame.reqId()) && !frame.reqId().isBlank()) {
      writer.send(session, ServerEnvelope.ack(frame.reqId(), null));
    }
  }
}
