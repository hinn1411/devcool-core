package com.devcool.adapters.in.websocket.handler.v2;

import com.devcool.adapters.in.websocket.dto.v2.ClientEnvelope;
import com.devcool.adapters.in.websocket.dto.v2.ResumeAckPayload;
import com.devcool.adapters.in.websocket.dto.v2.ResumeItem;
import com.devcool.adapters.in.websocket.dto.v2.ResumePayload;
import com.devcool.adapters.in.websocket.dto.v2.ServerEnvelope;
import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.model.ResumeResult.Replay;
import com.devcool.domain.chat.model.ResumeResult.Resync;
import com.devcool.domain.chat.port.in.ResumeChannelQuery;
import com.devcool.domain.chat.port.in.command.ResumeCommand;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * v2 {@code RESUME}: one ACK with the replayed items, or {@code resync}. An ACK over {@link
 * #MAX_ACK_BYTES} becomes a resync, so one frame never outgrows the 512 KB send buffer (P4-T01).
 */
@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class ResumeHandler implements FrameHandler<ResumePayload> {
  static final int MAX_ACK_BYTES = 256 * 1024;

  private final FrameWriter writer;
  private final ResumeChannelQuery resumeChannelQuery;

  @Override
  public String type() {
    return "RESUME";
  }

  @Override
  public Class<ResumePayload> payloadType() {
    return ResumePayload.class;
  }

  @Override
  public void handle(WebSocketSession session, ClientEnvelope frame, ResumePayload payload)
      throws IOException {
    long lastSeq = Required.field(payload.lastSeq(), "lastSeq");
    if (lastSeq < 0) {
      throw new InvalidFrameException("lastSeq must be >= 0");
    }
    ResumeResult result =
        resumeChannelQuery.resume(
            new ResumeCommand(
                AuthHandshakeInterceptor.userIdOf(session), ChannelIds.require(frame), lastSeq));
    writer.send(session, encodeWithinBudget(frame.reqId(), result));
  }

  /** Over budget → resync: the client reloads over REST instead of tripping the buffer limit. */
  private TextMessage encodeWithinBudget(String reqId, ResumeResult result) throws IOException {
    return switch (result) {
      case Resync resync ->
          writer.encode(ServerEnvelope.ack(reqId, ResumeAckPayload.resync(resync.latestSeq())));
      case Replay replay -> {
        List<ResumeItem> items = replay.items().stream().map(ResumeItem::from).toList();
        TextMessage message =
            writer.encode(
                ServerEnvelope.ack(reqId, ResumeAckPayload.replay(replay.upToSeq(), items)));
        yield message.getPayloadLength() <= MAX_ACK_BYTES
            ? message
            : writer.encode(ServerEnvelope.ack(reqId, ResumeAckPayload.resync(replay.latestSeq())));
      }
    };
  }
}
