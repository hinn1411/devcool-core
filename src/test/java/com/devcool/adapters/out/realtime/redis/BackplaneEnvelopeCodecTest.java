package com.devcool.adapters.out.realtime.redis;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.MessageEvent;
import com.devcool.domain.chat.model.MessageUpdatedEvent;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.chat.model.ReactionEvent;
import com.devcool.domain.chat.model.ReadReceiptEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.model.enums.ContentType;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** P4-T08 criterion 7: every event survives the wire; unknown input is dropped, not thrown. */
class BackplaneEnvelopeCodecTest {

  private static final Instant AT = Instant.parse("2026-11-30T10:00:00Z");

  private final BackplaneEnvelopeCodec codec =
      new BackplaneEnvelopeCodec(JsonMapper.builder().findAndAddModules().build());

  /** One per {@link RealtimeEvent} subtype: a new permitted type must be added here. */
  static Stream<RealtimeEvent> everyEventType() {
    return Stream.of(
        new MessageEvent(42L, 7L, ContentType.TEXT, "hi", 500L, 9L, AT, 499L),
        sampleUpdated(),
        new MessageDeletedEvent(42L, 500L, 9L, AT),
        new ReactionEvent(42L, 500L, "👍", 7L, true),
        new ReadReceiptEvent(42L, 7L, 9L),
        PresenceEvent.online(42L, 7L),
        PresenceEvent.offline(42L, 7L, AT),
        new TypingEvent(42L, 7L));
  }

  @ParameterizedTest
  @MethodSource("everyEventType")
  void roundTrips_everyEventType(RealtimeEvent event) {
    BackplaneEnvelope envelope = new BackplaneEnvelope("node-a", "c-1", event);

    assertThat(codec.decode(codec.encode(envelope))).contains(envelope);
  }

  @Test
  void roundTrips_aRestOriginWithoutConnectionId() {
    BackplaneEnvelope envelope =
        new BackplaneEnvelope("node-a", null, new MessageDeletedEvent(42L, 500L, 9L, AT));

    assertThat(codec.decode(codec.encode(envelope))).contains(envelope);
  }

  @Test
  void decode_unknownEventType_isEmpty() {
    String fromANewerNode =
        """
        {"v":1,"originNodeId":"node-b","originConnectionId":"c-1",
         "type":"FutureEvent","event":{"channelId":42}}
        """;

    assertThat(codec.decode(fromANewerNode)).isEmpty();
  }

  @Test
  void decode_unknownVersion_isEmpty() {
    String json =
        codec
            .encode(
                new BackplaneEnvelope("node-a", "c-1", new MessageDeletedEvent(42L, 1L, 1L, AT)))
            .replace("\"v\":1", "\"v\":2");

    assertThat(codec.decode(json)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"v\":1,\"originNodeId\":\"node-b\",\"type\":\"MessageDeletedEvent\"}",
        "{\"v\":1,\"originNodeId\":\"node-b\",\"type\":\"MessageDeletedEvent\",\"event\":null}",
        "{\"v\":1,\"originNodeId\":\"node-b\",\"type\":\"MessageDeletedEvent\",\"event\":{}}"
      })
  void decode_missingEventOrChannelId_isEmpty(String json) {
    assertThat(codec.decode(json)).isEmpty();
  }

  @Test
  void decode_malformedJson_isEmpty() {
    assertThat(codec.decode("{not json")).isEmpty();
  }

  private static MessageUpdatedEvent sampleUpdated() {
    return new MessageUpdatedEvent(42L, 500L, 9L, AT, "edited", 2, AT.plusSeconds(60));
  }

  /** P4-T13b #3: the listener peeks the type only; garbage is never shed by mistake. */
  @Test
  void isEphemeral_typingAndPresenceOnly() {
    assertThat(codec.isEphemeral(bytes(new TypingEvent(42L, 7L)))).isTrue();
    assertThat(codec.isEphemeral(bytes(PresenceEvent.online(42L, 7L)))).isTrue();
    assertThat(codec.isEphemeral(bytes(new ReadReceiptEvent(42L, 7L, 9L)))).isFalse();
    assertThat(codec.isEphemeral(bytes(new MessageDeletedEvent(42L, 500L, 9L, AT)))).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"{not json", "[]", "{}", "{\"type\":\"Nope\"}"})
  void isEphemeral_unreadable_isFalse(String body) {
    assertThat(codec.isEphemeral(body.getBytes(UTF_8))).isFalse();
  }

  private byte[] bytes(RealtimeEvent event) {
    return codec.encode(new BackplaneEnvelope("node-a", "c-1", event)).getBytes(UTF_8);
  }
}
