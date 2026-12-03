package com.devcool.adapters.in.websocket.handler.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.chat.model.MessageItem;
import com.devcool.domain.chat.model.ResumeResult.Replay;
import com.devcool.domain.chat.model.ResumeResult.Resync;
import com.devcool.domain.chat.model.enums.ContentType;
import com.devcool.domain.chat.port.in.ResumeChannelQuery;
import com.devcool.domain.chat.port.in.command.ResumeCommand;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.WebSocketSession;

/** v2 RESUME: one ACK with {upToSeq, items}, or {resync, latestSeq} (P4-T09). */
@ExtendWith(MockitoExtension.class)
class ResumeHandlerTest {

  private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
  private static final String RESUME_40 =
      """
      {"v":2,"type":"RESUME","reqId":"r-1","channelId":42,"payload":{"lastSeq":40}}
      """;

  @Mock private WebSocketSession session;
  @Mock private ResumeChannelQuery query;

  private V2Harness harness;

  @BeforeEach
  void setUp() {
    harness = new V2Harness(session, writer -> new ResumeHandler(writer, query));
  }

  @Test
  void replay_isOneAck_withNewAndDeletedItemsInSeqOrder() throws Exception {
    when(query.resume(new ResumeCommand(V2Harness.USER, 42L, 40L)))
        .thenReturn(new Replay(42L, 42L, List.of(live(41, "hi"), tombstone(42))));

    harness.dispatch(RESUME_40);

    JsonNode ack = harness.onlyReply();
    assertThat(ack.path("type").asText()).isEqualTo("ACK");
    assertThat(ack.path("reqId").asText()).isEqualTo("r-1");
    JsonNode payload = ack.path("payload");
    assertThat(payload.path("upToSeq").asLong()).isEqualTo(42L);
    assertThat(payload.has("resync")).isFalse();
    JsonNode items = payload.path("items");
    assertThat(items).hasSize(2);

    JsonNode created = items.get(0);
    assertThat(created.path("kind").asText()).isEqualTo("NEW");
    assertThat(created.path("messageId").asLong()).isEqualTo(1041L);
    assertThat(created.path("seq").asLong()).isEqualTo(41L);
    assertThat(created.path("senderId").asLong()).isEqualTo(V2Harness.USER);
    assertThat(created.path("contentType").asText()).isEqualTo("TEXT");
    assertThat(created.path("content").asText()).isEqualTo("hi");
    assertThat(created.path("createdTime").asText()).isEqualTo(T0.plusSeconds(41).toString());

    JsonNode deleted = items.get(1);
    assertThat(deleted.path("kind").asText()).isEqualTo("DELETED");
    assertThat(deleted.path("messageId").asLong()).isEqualTo(1042L);
    assertThat(deleted.path("seq").asLong()).isEqualTo(42L);
    assertThat(deleted.path("createdTime").asText()).isEqualTo(T0.plusSeconds(42).toString());
    assertThat(deleted.has("content")).isFalse();
    assertThat(deleted.has("senderId")).isFalse();
    assertThat(deleted.has("contentType")).isFalse();
  }

  @Test
  void emptyReplay_acksUpToSeq_withNoItems() throws Exception {
    when(query.resume(new ResumeCommand(V2Harness.USER, 42L, 40L)))
        .thenReturn(new Replay(40L, 40L, List.of()));

    harness.dispatch(RESUME_40);

    JsonNode payload = harness.onlyReply().path("payload");
    assertThat(payload.path("upToSeq").asLong()).isEqualTo(40L);
    assertThat(payload.path("items")).isEmpty();
  }

  @Test
  void resync_isOneAck_withResyncAndLatestSeq_andNoItems() throws Exception {
    when(query.resume(new ResumeCommand(V2Harness.USER, 42L, 40L))).thenReturn(new Resync(1044L));

    harness.dispatch(RESUME_40);

    JsonNode ack = harness.onlyReply();
    assertThat(ack.path("type").asText()).isEqualTo("ACK");
    assertThat(ack.path("reqId").asText()).isEqualTo("r-1");
    assertThat(ack.path("payload").path("resync").asBoolean()).isTrue();
    assertThat(ack.path("payload").path("latestSeq").asLong()).isEqualTo(1044L);
    assertThat(ack.path("payload").has("items")).isFalse();
    assertThat(ack.path("payload").has("upToSeq")).isFalse();
  }

  @Test
  void replayOverTheByteBudget_becomesResync() throws Exception {
    // 100 × 1,000 four-byte emoji ≈ 400 KB > 256 KB.
    when(query.resume(new ResumeCommand(V2Harness.USER, 42L, 40L)))
        .thenReturn(new Replay(140L, 140L, bulky(100)));

    harness.dispatch(RESUME_40);

    JsonNode payload = harness.onlyReply().path("payload");
    assertThat(payload.path("resync").asBoolean()).isTrue();
    assertThat(payload.path("latestSeq").asLong()).isEqualTo(140L);
    assertThat(payload.has("items")).isFalse();
  }

  @Test
  void replayJustUnderTheByteBudget_isSent() throws Exception {
    // 50 × 1,000 four-byte emoji ≈ 200 KB < 256 KB.
    when(query.resume(new ResumeCommand(V2Harness.USER, 42L, 40L)))
        .thenReturn(new Replay(90L, 90L, bulky(50)));

    harness.dispatch(RESUME_40);

    JsonNode payload = harness.onlyReply().path("payload");
    assertThat(payload.has("resync")).isFalse();
    assertThat(payload.path("items")).hasSize(50);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"v\":2,\"type\":\"RESUME\",\"reqId\":\"r-2\",\"channelId\":42,\"payload\":{}}",
        "{\"v\":2,\"type\":\"RESUME\",\"reqId\":\"r-2\",\"channelId\":42,\"payload\":{\"lastSeq\":-1}}",
        "{\"v\":2,\"type\":\"RESUME\",\"reqId\":\"r-2\",\"payload\":{\"lastSeq\":40}}"
      })
  void missingOrNegativeLastSeq_orMissingChannel_nacksInvalid_withoutQuerying(String frame)
      throws Exception {
    harness.dispatch(frame);

    JsonNode nack = harness.onlyReply();
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo("r-2");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("INVALID");
    verifyNoInteractions(query);
  }

  private static List<MessageItem> bulky(int count) {
    String content = "😀".repeat(1000);
    return LongStream.rangeClosed(41, 40 + count).mapToObj(seq -> live(seq, content)).toList();
  }

  private static MessageItem live(long seq, String content) {
    return MessageItem.builder()
        .id(1000 + seq)
        .channelId(42L)
        .seq(seq)
        .userId(V2Harness.USER)
        .contentType(ContentType.TEXT)
        .content(content)
        .createdTime(T0.plusSeconds(seq))
        .build();
  }

  private static MessageItem tombstone(long seq) {
    return MessageItem.builder()
        .id(1000 + seq)
        .channelId(42L)
        .seq(seq)
        .userId(V2Harness.USER)
        .contentType(ContentType.TEXT)
        .createdTime(T0.plusSeconds(seq))
        .deletedTime(T0.plusSeconds(500))
        .build();
  }
}
