package com.devcool.adapters.in.websocket.handler.v2;

import com.devcool.adapters.in.websocket.dto.v2.ClientEnvelope;
import com.devcool.adapters.in.websocket.dto.v2.ResumePayload;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.ResumeChannelQuery;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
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
    throw new UnsupportedOperationException("P4-T09 Red");
  }
}
