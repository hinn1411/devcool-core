package com.devcool.adapters.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.devcool.domain.chat.port.in.SendMessageUseCase;
import com.devcool.support.AbstractWsIT;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.CloseStatus;

/** Protocol v2 over a real socket (P4-T02, ADR-0005). */
class WsProtocolV2IT extends AbstractWsIT {

  /** Same spy as {@link WsVirtualThreadsIT}, so both share one cached context. */
  @MockitoSpyBean SendMessageUseCase sendMessageUseCase;

  @Test
  void send_acksWithTheReqIdAndIds_andTheListenerGetsMessageNew() throws Exception {
    Account sender = signUp("v2s");
    Account receiver = signUp("v2r");
    Long channelId = createLounge(sender, receiver);
    Client listening = connect(receiver);
    subscribe(listening, channelId);
    Client sending = connect(sender);
    String key = uuid();

    sendFrame(
        sending,
        v2(
            "SEND",
            channelId,
            "r-1",
            Map.of("clientMsgId", key, "contentType", "TEXT", "content", "hello v2")));

    JsonNode ack = json.readTree(awaitFrame(sending));
    assertThat(ack.path("v").asInt()).isEqualTo(2);
    assertThat(ack.path("type").asText()).isEqualTo("ACK");
    assertThat(ack.path("reqId").asText()).isEqualTo("r-1");
    assertThat(ack.path("payload").path("clientMsgId").asText()).isEqualTo(key);
    long messageId = ack.path("payload").path("messageId").asLong();
    long seq = ack.path("payload").path("seq").asLong();
    assertThat(messageId).isPositive();
    assertThat(seq).isPositive();
    assertThat(ack.path("payload").path("createdTime").asText()).isNotBlank();

    JsonNode push = json.readTree(awaitFrame(listening));
    assertThat(push.path("v").asInt()).isEqualTo(2);
    assertThat(push.path("type").asText()).isEqualTo("MESSAGE_NEW");
    assertThat(push.path("channelId").asLong()).isEqualTo(channelId);
    assertThat(push.path("payload").path("messageId").asLong()).isEqualTo(messageId);
    assertThat(push.path("payload").path("seq").asLong()).isEqualTo(seq);
    assertThat(push.path("payload").path("senderId").asLong()).isEqualTo(sender.id());
    assertThat(push.path("payload").path("content").asText()).isEqualTo("hello v2");
    assertThat(push.path("payload").path("createdTime").asText()).isNotBlank();
  }

  @Test
  void subscribeByNonMember_nacksForbidden_andTheSocketStaysUsable() throws Exception {
    Account owner = signUp("v2o");
    Account member = signUp("v2m");
    Account outsider = signUp("v2x");
    Long foreign = createLounge(owner, member);
    Long own = createLounge(outsider, member);
    Client client = connect(outsider);

    sendFrame(client, v2("SUBSCRIBE", foreign, "r-2", null));

    JsonNode nack = json.readTree(awaitFrame(client));
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo("r-2");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("FORBIDDEN");
    subscribe(client, own);
    assertThat(client.session().isOpen()).isTrue();
  }

  @Test
  void unexpectedServerFailure_nacksInternal_andTheSocketStaysUsable() throws Exception {
    Account sender = signUp("v2f");
    Long channelId = createLounge(sender, signUp("v2g"));
    Client client = connect(sender);
    doThrow(new IllegalStateException("simulated failure"))
        .doCallRealMethod()
        .when(sendMessageUseCase)
        .sendMessage(any(), any());

    String failed = send(client, channelId, "first");

    JsonNode nack = json.readTree(awaitFrame(client));
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo(failed);
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("INTERNAL");
    sendAndAwaitAck(client, channelId, "second");
  }

  @Test
  void resume_replaysMissedMessagesInSeqOrder_withTheDeletedOneAsATombstone() throws Exception {
    Account sender = signUp("v2rs");
    Account receiver = signUp("v2rr");
    Long channelId = createLounge(sender, receiver);
    Client sending = connect(sender);
    JsonNode first = sendAck(sending, channelId, "one");
    JsonNode second = sendAck(sending, channelId, "two");
    JsonNode third = sendAck(sending, channelId, "three");
    sendFrame(
        sending,
        v2("DELETE", channelId, "r-del", Map.of("messageId", second.path("messageId").asLong())));
    assertThat(json.readTree(awaitFrame(sending)).path("type").asText()).isEqualTo("ACK");
    Client resuming = connect(receiver);
    long lastSeq = first.path("seq").asLong() - 1;

    sendFrame(resuming, v2("RESUME", channelId, "r-res", Map.of("lastSeq", lastSeq)));

    JsonNode ack = json.readTree(awaitFrame(resuming));
    assertThat(ack.path("type").asText()).isEqualTo("ACK");
    assertThat(ack.path("reqId").asText()).isEqualTo("r-res");
    JsonNode items = ack.path("payload").path("items");
    assertThat(items).hasSize(3);
    assertThat(items.get(0).path("kind").asText()).isEqualTo("NEW");
    assertThat(items.get(0).path("content").asText()).isEqualTo("one");
    assertThat(items.get(1).path("kind").asText()).isEqualTo("DELETED");
    assertThat(items.get(1).path("seq").asLong()).isEqualTo(second.path("seq").asLong());
    assertThat(items.get(1).has("content")).isFalse();
    assertThat(items.get(2).path("kind").asText()).isEqualTo("NEW");
    assertThat(items.get(2).path("content").asText()).isEqualTo("three");
    assertThat(ack.path("payload").path("upToSeq").asLong()).isEqualTo(third.path("seq").asLong());
  }

  @Test
  void resumeByNonMember_nacksForbidden_andTheSocketStaysUsable() throws Exception {
    Account owner = signUp("v2ro");
    Account outsider = signUp("v2rx");
    Long foreign = createLounge(owner, signUp("v2rm"));
    Long own = createLounge(outsider, signUp("v2rn"));
    Client client = connect(outsider);

    sendFrame(client, v2("RESUME", foreign, "r-4", Map.of("lastSeq", 0)));

    JsonNode nack = json.readTree(awaitFrame(client));
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo("r-4");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("FORBIDDEN");
    subscribe(client, own);
    assertThat(client.session().isOpen()).isTrue();
  }

  @Test
  void unknownProtocolVersion_closesWith4400() throws Exception {
    Account account = signUp("v2v");
    Client client = connect(account);

    sendFrame(client, Map.of("v", 3, "type", "SUBSCRIBE", "reqId", "r-3", "channelId", 1));

    assertThat(client.closed())
        .succeedsWithin(TIMEOUT)
        .extracting(CloseStatus::getCode)
        .isEqualTo(4400);
  }

  /** SENDs and returns the ACK payload ({messageId, seq, …}). */
  private JsonNode sendAck(Client client, Long channelId, String content) throws Exception {
    String reqId = send(client, channelId, content);
    JsonNode ack = json.readTree(awaitFrame(client));
    assertThat(ack.path("reqId").asText()).isEqualTo(reqId);
    return ack.path("payload");
  }
}
