package com.devcool.adapters.in.websocket.handler.v2;

import com.devcool.adapters.in.websocket.dto.v2.ClientEnvelope;
import com.devcool.adapters.in.websocket.dto.v2.NackCode;
import com.devcool.adapters.in.websocket.dto.v2.ServerEnvelope;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.common.DomainException;
import com.devcool.domain.common.RateLimitedException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

/**
 * Routes v2 frames by type; every failure is one NACK, never a close (ADR-0005). A frame without a
 * reqId whose handler allows that (TYPING) gets no reply at all.
 */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public final class FrameDispatcher {

  private static final Logger log = LoggerFactory.getLogger(FrameDispatcher.class);

  private final ObjectMapper objectMapper;
  private final FrameWriter writer;
  private final Map<String, FrameHandler<?>> handlers = new HashMap<>();

  public FrameDispatcher(
      ObjectMapper objectMapper, FrameWriter writer, List<FrameHandler<?>> handlers) {
    this.objectMapper = objectMapper;
    this.writer = writer;
    for (FrameHandler<?> handler : handlers) {
      if (Objects.nonNull(this.handlers.put(handler.type(), handler))) {
        throw new IllegalStateException("Two handlers for " + handler.type());
      }
    }
  }

  public void dispatch(WebSocketSession session, JsonNode frame) throws IOException {
    try {
      route(session, frame);
    } catch (InvalidFrameException ex) {
      fail(session, frame, NackCode.INVALID, ex.getMessage(), null);
    } catch (RateLimitedException ex) {
      fail(
          session,
          frame,
          NackCode.RATE_LIMITED,
          ex.getErrorCode().code(),
          ex.retryAfter().toMillis());
    } catch (DomainException ex) {
      fail(
          session,
          frame,
          NackCodeMapper.toNackCode(ex.getErrorCode()),
          ex.getErrorCode().code(),
          null);
    } catch (RuntimeException ex) {
      // MDC already carries userId and connectionId.
      log.error("Unhandled {} frame failure", textOrNull(frame.get("type")), ex);
      fail(session, frame, NackCode.INTERNAL, "Internal error", null);
    }
  }

  private void route(WebSocketSession session, JsonNode tree) throws IOException {
    String type = textOrNull(tree.get("type"));
    if (Objects.isNull(type)) {
      throw new InvalidFrameException("Missing type");
    }
    ClientEnvelope parsed = read(tree, ClientEnvelope.class, "Invalid envelope");
    FrameHandler<?> handler = handlers.get(type);
    if (Objects.isNull(handler)) {
      fail(session, tree, NackCode.UNSUPPORTED, "Unsupported type", null);
      return;
    }
    String reqId = textOrNull(tree.get("reqId"));
    if (Objects.isNull(reqId) && handler.requiresReqId()) {
      throw new InvalidFrameException("Missing reqId");
    }
    // Handlers see the same reqId as the dispatcher: a blank or non-text one is null.
    ClientEnvelope frame =
        new ClientEnvelope(parsed.v(), parsed.type(), reqId, parsed.channelId(), parsed.payload());
    handle(session, frame, handler);
  }

  /**
   * One NACK, unless the frame is fire-and-forget: no reqId, and its handler allows that (TYPING).
   * Then nothing is sent, whatever failed.
   */
  private void fail(
      WebSocketSession session, JsonNode frame, NackCode code, String message, Long retryAfterMs)
      throws IOException {
    String reqId = textOrNull(frame.get("reqId"));
    String type = textOrNull(frame.get("type"));
    FrameHandler<?> handler = Objects.isNull(type) ? null : handlers.get(type);
    boolean fireAndForget =
        Objects.isNull(reqId) && Objects.nonNull(handler) && !handler.requiresReqId();
    if (!fireAndForget) {
      writer.send(session, ServerEnvelope.nack(reqId, code, message, retryAfterMs));
    }
  }

  private <P> void handle(WebSocketSession session, ClientEnvelope frame, FrameHandler<P> handler)
      throws IOException {
    JsonNode payload =
        Objects.isNull(frame.payload()) || frame.payload().isNull()
            ? objectMapper.createObjectNode()
            : frame.payload();
    handler.handle(session, frame, read(payload, handler.payloadType(), "Invalid payload"));
  }

  private <T> T read(JsonNode node, Class<T> type, String problem) {
    try {
      return objectMapper.treeToValue(node, type);
    } catch (JsonProcessingException | IllegalArgumentException ex) {
      throw new InvalidFrameException(problem);
    }
  }

  /** Blank counts as missing. */
  private static String textOrNull(JsonNode node) {
    return Objects.nonNull(node) && node.isTextual() && !node.asText().isBlank()
        ? node.asText()
        : null;
  }
}
