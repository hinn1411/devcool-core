package com.devcool.adapters.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.support.AbstractWsIT;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * P4-T12 over real sockets and the Valkey backplane. "Nothing back" = the next frame after a PING
 * is its PONG.
 */
class WsTypingIT extends AbstractWsIT {

  private Account alice;
  private Account bob;
  private Long channelId;
  private Client aliceWs;
  private Client bobWs;

  /** Alice and Bob share a lounge, both subscribed. */
  @BeforeEach
  void seed() throws Exception {
    alice = signUp("tya");
    bob = signUp("tyb");
    channelId = createLounge(alice, bob);
    aliceWs = connect(alice);
    subscribe(aliceWs, channelId);
    bobWs = connect(bob);
    subscribe(bobWs, channelId);
  }

  /** Done when #1, #4: fire-and-forget reaches other subscribers, not the sender's socket. */
  @Test
  void typingWithoutReqId_reachesOtherSubscribersAndOtherTabs_butNothingComesBack()
      throws Exception {
    Client aliceOtherTab = connect(alice);
    subscribe(aliceOtherTab, channelId);

    sendFrame(aliceWs, v2("TYPING", channelId, null, null));

    for (Client other : new Client[] {bobWs, aliceOtherTab}) {
      JsonNode typing = json.readTree(awaitFrame(other));
      assertThat(typing.path("type").asText()).as(typing.toString()).isEqualTo("TYPING");
      assertThat(typing.hasNonNull("reqId")).isFalse();
      assertThat(typing.path("channelId").asLong()).isEqualTo(channelId);
      assertThat(typing.path("payload").path("userId").asLong()).isEqualTo(alice.id());
    }
    assertNothingBack(aliceWs);
  }

  /** Done when #2, #5: ACK, then NACK RATE_LIMITED within 2 s on the same connection. */
  @Test
  void typingWithReqId_isAcked_andASecondWithinTwoSecondsIsRateLimited() throws Exception {
    JsonNode first = request(aliceWs);
    assertThat(first.path("type").asText()).as(first.toString()).isEqualTo("ACK");
    assertThat(json.readTree(awaitFrame(bobWs)).path("type").asText()).isEqualTo("TYPING");

    JsonNode second = request(aliceWs);

    assertThat(second.path("type").asText()).as(second.toString()).isEqualTo("NACK");
    assertThat(second.path("payload").path("code").asText()).isEqualTo("RATE_LIMITED");
    assertThat(second.path("payload").path("retryAfterMs").asLong()).isBetween(1L, 2000L);
    assertNothingBack(bobWs);
  }

  /** Done when #3, #5 (negative authz): a non-member's typing reaches nobody. */
  @Test
  void nonMember_withReqId_nacksForbidden_withoutReqId_getsNothing_andNobodyGetsTyping()
      throws Exception {
    Client mallory = connect(signUp("tym"));

    JsonNode nack = request(mallory);
    sendFrame(mallory, v2("TYPING", channelId, null, null));

    assertThat(nack.path("type").asText()).as(nack.toString()).isEqualTo("NACK");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("FORBIDDEN");
    assertNothingBack(mallory);
    assertNothingBack(bobWs);
  }

  /** One TYPING with a fresh reqId on {@link #channelId}; returns the reply carrying it. */
  private JsonNode request(Client client) throws Exception {
    String reqId = uuid();
    sendFrame(client, v2("TYPING", channelId, reqId, null));
    JsonNode reply = json.readTree(awaitFrame(client));
    assertThat(reply.path("reqId").asText()).as(reply.toString()).isEqualTo(reqId);
    return reply;
  }

  private void assertNothingBack(Client client) throws Exception {
    String reqId = uuid();
    sendFrame(client, v2("PING", null, reqId, null));
    JsonNode next = json.readTree(awaitFrame(client));
    assertThat(next.path("type").asText()).as("expected only PONG, got %s", next).isEqualTo("PONG");
    assertThat(next.path("reqId").asText()).isEqualTo(reqId);
  }
}
