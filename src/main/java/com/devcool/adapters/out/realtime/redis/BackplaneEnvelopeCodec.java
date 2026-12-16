package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Wire format {@code {v, originNodeId, originConnectionId, type, event}}; unknown input drops. */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the shared ObjectMapper; not owned state")
public class BackplaneEnvelopeCodec {

  private static final Logger log = LoggerFactory.getLogger(BackplaneEnvelopeCodec.class);
  private static final int VERSION = 1;

  /** Permitted subtypes by simple name: new event types need no change here. */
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

  /** Reads only the {@code type}; false for anything unreadable, so it is never shed by mistake. */
  public boolean isEphemeral(byte[] json) {
    try (JsonParser parser = objectMapper.createParser(json)) {
      if (parser.nextToken() != JsonToken.START_OBJECT) {
        return false;
      }
      while (parser.nextToken() == JsonToken.FIELD_NAME) {
        String field = parser.currentName();
        JsonToken value = parser.nextToken();
        if ("type".equals(field)) {
          return value == JsonToken.VALUE_STRING
              && RealtimeEvent.ephemeral(TYPES.get(parser.getText()));
        }
        parser.skipChildren(); // type precedes event, so the event body is never read
      }
      return false;
    } catch (IOException e) {
      return false;
    }
  }

  /** Empty (and logged) for anything this node can't deliver safely. */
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
      JsonNode eventNode = root.get("event");
      RealtimeEvent event =
          eventNode != null && eventNode.isObject()
              ? objectMapper.treeToValue(eventNode, type)
              : null;
      if (event == null || event.channelId() == null) {
        log.warn("Dropped a backplane {} without an event or channelId", type.getSimpleName());
        return Optional.empty();
      }
      return Optional.of(
          new BackplaneEnvelope(
              textOrNull(root, "originNodeId"), textOrNull(root, "originConnectionId"), event));
    } catch (JsonProcessingException | IllegalArgumentException e) {
      // Jackson messages can quote field values (message content): class + a short prefix only.
      log.warn("Dropped a malformed backplane message: {}", describe(e));
      return Optional.empty();
    }
  }

  private static String describe(Exception e) {
    String message =
        e instanceof JsonProcessingException jpe ? jpe.getOriginalMessage() : e.getMessage();
    String head = message == null ? "" : message.substring(0, Math.min(message.length(), 100));
    return e.getClass().getSimpleName() + ": " + head;
  }

  private static String textOrNull(JsonNode root, String field) {
    JsonNode node = root.get(field);
    return node == null || node.isNull() ? null : node.asText();
  }
}
