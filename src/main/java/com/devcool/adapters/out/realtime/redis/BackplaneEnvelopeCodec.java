package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JSON wire format {@code {"v":1,"originNodeId","originConnectionId","type","event"}}. During a
 * rolling deploy a node may receive a type it doesn't know: that event is dropped, not thrown.
 */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the shared ObjectMapper; not owned state")
public class BackplaneEnvelopeCodec {

  private static final Logger log = LoggerFactory.getLogger(BackplaneEnvelopeCodec.class);
  private static final int VERSION = 1;

  /** Every permitted subtype by simple name: a new event type needs no change here. */
  private static final Map<String, Class<? extends RealtimeEvent>> TYPES =
      Arrays.stream(RealtimeEvent.class.getPermittedSubclasses())
          .<Class<? extends RealtimeEvent>>map(c -> c.asSubclass(RealtimeEvent.class))
          .collect(Collectors.toUnmodifiableMap(Class::getSimpleName, c -> c));

  private final ObjectMapper objectMapper;

  public BackplaneEnvelopeCodec(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public String encode(BackplaneEnvelope envelope) {
    ObjectNode root = objectMapper.createObjectNode();
    root.put("v", VERSION);
    root.put("originNodeId", envelope.originNodeId());
    root.put("originConnectionId", envelope.originConnectionId());
    root.put("type", envelope.event().getClass().getSimpleName());
    root.set("event", objectMapper.valueToTree(envelope.event()));
    try {
      return objectMapper.writeValueAsString(root);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot encode " + root.get("type"), e);
    }
  }

  /** Empty for malformed JSON, an unknown version or an unknown event type. */
  public Optional<BackplaneEnvelope> decode(String json) {
    try {
      JsonNode root = objectMapper.readTree(json);
      if (root.path("v").asInt() != VERSION) {
        log.warn("Dropped a backplane message with version {}", root.path("v"));
        return Optional.empty();
      }
      Class<? extends RealtimeEvent> type = TYPES.get(root.path("type").asText());
      if (type == null) {
        log.warn("Dropped a backplane message of unknown type {}", root.path("type"));
        return Optional.empty();
      }
      return Optional.of(
          new BackplaneEnvelope(
              textOrNull(root, "originNodeId"),
              textOrNull(root, "originConnectionId"),
              objectMapper.treeToValue(root.get("event"), type)));
    } catch (JsonProcessingException | IllegalArgumentException e) {
      log.warn("Dropped a malformed backplane message: {}", e.toString());
      return Optional.empty();
    }
  }

  private static String textOrNull(JsonNode root, String field) {
    JsonNode node = root.get(field);
    return node == null || node.isNull() ? null : node.asText();
  }
}
