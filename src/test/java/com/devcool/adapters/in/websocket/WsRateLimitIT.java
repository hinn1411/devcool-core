package com.devcool.adapters.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.support.AbstractWsIT;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** P4-T13 over a real socket: the SEND budget (10/s, burst 20) is enforced per user. */
class WsRateLimitIT extends AbstractWsIT {

  /**
   * Done when #2. 40 SENDs back to back: the first 20 spend the burst and are ACKed; later ones are
   * NACKed RATE_LIMITED with a wait of at most one refill (100 ms). 40, not 21: a slow machine may
   * refill a few tokens while they run. The socket stays usable.
   */
  @Test
  void sendBurst_overTwenty_isNackedRateLimited_withRetryAfterMs() throws Exception {
    Account sender = signUp("rls");
    Account other = signUp("rlo");
    Long channelId = createLounge(sender, other);
    Client client = connect(sender);

    List<String> reqIds = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      reqIds.add(send(client, channelId, "burst " + i));
    }
    Map<String, JsonNode> repliesByReqId = new HashMap<>();
    while (repliesByReqId.size() < reqIds.size()) {
      JsonNode frame = json.readTree(awaitFrame(client));
      String type = frame.path("type").asText();
      if (type.equals("ACK") || type.equals("NACK")) {
        repliesByReqId.put(frame.path("reqId").asText(), frame);
      }
    }

    for (String reqId : reqIds.subList(0, 20)) {
      assertThat(repliesByReqId.get(reqId).path("type").asText()).isEqualTo("ACK");
    }
    List<JsonNode> refused =
        reqIds.stream()
            .map(repliesByReqId::get)
            .filter(reply -> reply.path("type").asText().equals("NACK"))
            .toList();
    assertThat(refused).as("no SEND was rate limited").isNotEmpty();
    assertThat(refused)
        .allSatisfy(
            nack -> {
              assertThat(nack.path("payload").path("code").asText()).isEqualTo("RATE_LIMITED");
              assertThat(nack.path("payload").path("retryAfterMs").asLong()).isBetween(1L, 100L);
            });
    assertThat(client.session().isOpen()).isTrue();
  }
}
