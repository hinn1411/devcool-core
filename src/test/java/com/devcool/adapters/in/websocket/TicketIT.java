package com.devcool.adapters.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesRegex;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.support.AbstractWsIT;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

/** One-time WS tickets and the origin allowlist (P4-T06, ADR-0011). */
class TicketIT extends AbstractWsIT {

  private static final String ALLOWED_ORIGIN = "http://localhost:5173";
  private static final Map<String, String> ALLOWED = Map.of("Origin", ALLOWED_ORIGIN);
  private static final int SWITCHING_PROTOCOLS = 101;

  @Autowired RedeemTicketUseCase redeemTicket;
  @Autowired StringRedisTemplate redis;
  @Autowired JdbcTemplate jdbc;

  @Nested
  class Issue {

    @Test
    void issuesTicketForAuthenticatedUser() throws Exception {
      Account alice = signUp("tk");

      mvc.perform(
              post("/api/v1/ws/ticket")
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.accessToken()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.ticket").value(matchesRegex("^[A-Za-z0-9_-]{43}$")))
          .andExpect(jsonPath("$.data.expiresIn").value(30));
    }

    /** 20 tickets a minute per user, then 429 + Retry-After. */
    @Test
    void overTheTicketBudget_is429WithRetryAfter() throws Exception {
      Account alice = signUp("tkrl");
      List<Integer> statuses = new ArrayList<>();
      String retryAfter = null;
      // 25, not 21: refill may return a token while these run.
      for (int i = 0; i < 25; i++) {
        var response =
            mvc.perform(
                    post("/api/v1/ws/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.accessToken()))
                .andReturn()
                .getResponse();
        statuses.add(response.getStatus());
        if (retryAfter == null && response.getStatus() == 429) {
          retryAfter = response.getHeader(HttpHeaders.RETRY_AFTER);
        }
      }

      assertThat(statuses.subList(0, 20)).containsOnly(200);
      assertThat(retryAfter).as("no 429 in 25 issues").isNotNull();
      assertThat(Integer.parseInt(retryAfter)).isPositive();
    }

    @Test
    void issueRejectsMissingBearer() throws Exception {
      mvc.perform(post("/api/v1/ws/ticket")).andExpect(status().isUnauthorized());
    }

    @Test
    void issueRejectsInvalidBearer() throws Exception {
      mvc.perform(post("/api/v1/ws/ticket").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
          .andExpect(status().isUnauthorized());
    }

    /** Checks the TTL instead of waiting 30 s. */
    @Test
    void ticketKeyExpiresWithinTtl() throws Exception {
      String ticket = issueTicket(signUp("tke"));

      Long ttl = redis.getExpire("ws:ticket:" + ticket, TimeUnit.SECONDS);

      assertThat(ttl).isBetween(1L, 30L);
    }
  }

  @Nested
  class Redeem {

    @Test
    void handshakeWithFreshTicketBindsIssuer() throws Exception {
      Account sender = signUp("tks");
      Account receiver = signUp("tkr");
      Long channelId = createLounge(sender, receiver);
      Client listening = connect(receiver);
      subscribe(listening, channelId);
      Client sending = connect(sender);

      sendAndAwaitAck(sending, channelId, "via ticket");

      JsonNode push = json.readTree(awaitFrame(listening));
      assertThat(push.path("type").asText()).isEqualTo("MESSAGE_NEW");
      assertThat(push.path("payload").path("senderId").asLong()).isEqualTo(sender.id());
    }

    @Test
    void rejectsMissingTicket() throws Exception {
      assertThat(handshakeStatus("/ws", ALLOWED)).isEqualTo(401);
    }

    @Test
    void rejectsUnknownTicket() throws Exception {
      assertThat(handshakeStatus("/ws?ticket=" + "x".repeat(43), ALLOWED)).isEqualTo(401);
    }

    @Test
    void rejectsReusedTicket() throws Exception {
      String ticket = issueTicket(signUp("tku"));

      assertThat(handshakeStatus("/ws?ticket=" + ticket, ALLOWED)).isEqualTo(SWITCHING_PROTOCOLS);
      assertThat(handshakeStatus("/ws?ticket=" + ticket, ALLOWED)).isEqualTo(401);
    }

    @Test
    void expiredTicketIsRejected() throws Exception {
      String ticket = issueTicket(signUp("tkx"));
      redis.delete("ws:ticket:" + ticket); // what the TTL does after 30 s

      assertThat(handshakeStatus("/ws?ticket=" + ticket, ALLOWED)).isEqualTo(401);
    }

    @Test
    void blockedUserTicketIsRejected() throws Exception {
      Account alice = signUp("tkk");
      String ticket = issueTicket(alice);
      jdbc.update("update app_user set status = 'BLOCKED' where id = ?", alice.id());

      assertThat(handshakeStatus("/ws?ticket=" + ticket, ALLOWED)).isEqualTo(401);
    }

    @Test
    void bearerHeaderWithoutTicketIsRejected() throws Exception {
      Account alice = signUp("tkb");

      int status =
          handshakeStatus(
              "/ws",
              Map.of("Origin", ALLOWED_ORIGIN, "Authorization", "Bearer " + alice.accessToken()));

      assertThat(status).isEqualTo(401);
    }

    @Test
    void concurrentRedeemSucceedsOnce() throws Exception {
      Account alice = signUp("tkc");
      String ticket = issueTicket(alice);
      int threads = 20;
      CountDownLatch start = new CountDownLatch(1);
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      try {
        List<Future<Optional<Long>>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
          results.add(
              pool.submit(
                  () -> {
                    start.await();
                    return redeemTicket.redeem(ticket);
                  }));
        }
        start.countDown();

        List<Long> winners = new ArrayList<>();
        for (Future<Optional<Long>> result : results) {
          result.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS).ifPresent(winners::add);
        }
        assertThat(winners).containsExactly(alice.id());
      } finally {
        pool.shutdownNow();
      }
    }
  }

  @Nested
  class OriginCheck {

    @Test
    void foreignOriginIs403() throws Exception {
      String ticket = issueTicket(signUp("tko"));

      assertThat(handshakeStatus("/ws?ticket=" + ticket, Map.of("Origin", "https://evil.example")))
          .isEqualTo(403);
    }

    @Test
    void allowedOriginUpgrades() throws Exception {
      String ticket = issueTicket(signUp("tka"));

      assertThat(handshakeStatus("/ws?ticket=" + ticket, ALLOWED)).isEqualTo(SWITCHING_PROTOCOLS);
    }

    /** No Origin (non-browser) skips the origin check, not the ticket. */
    @Test
    void noOriginStillNeedsTicket() throws Exception {
      assertThat(handshakeStatus("/ws", Map.of())).isEqualTo(401);
    }
  }
}
