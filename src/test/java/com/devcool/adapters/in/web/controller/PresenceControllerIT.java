package com.devcool.adapters.in.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpHeaders.RETRY_AFTER;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devcool.domain.auth.port.out.TokenIssuerPort;
import com.devcool.domain.common.ErrorCode;
import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import com.devcool.support.AbstractIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** P4-T10 slice D: Done when #6, GET /api/v1/presence over HTTP with real Postgres and Valkey. */
class PresenceControllerIT extends AbstractIntegrationTest {

  private static final Instant SEEN = Instant.parse("2026-12-04T10:00:00Z");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired TokenIssuerPort tokenIssuer;
  @Autowired UserPort userPort;
  @Autowired PresencePort presence;

  private long alice;
  private long bob; // co-member, online
  private long dave; // co-member, offline, seen before
  private long carol; // online, but shares no channel with alice

  @BeforeEach
  void seed() {
    alice = user();
    bob = user();
    dave = user();
    carol = user();
    channel(alice, bob, dave);
    channel(carol);
    touch(presence, bob, "conn-bob", Duration.ofSeconds(60));
    touch(presence, carol, "conn-carol", Duration.ofSeconds(60));
    jdbc.update("update app_user set last_seen_at = ? where id = ?", Timestamp.from(SEEN), dave);
  }

  @Test
  void coMembers_getOnlineAndLastSeen_othersOmitted() throws Exception {
    String body =
        pull(alice, bob + "," + carol + "," + dave)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    List<Map<String, Object>> data = JsonPath.read(body, "$.data");
    assertThat(data)
        .extracting(row -> row.get("userId"))
        .containsExactly(String.valueOf(bob), String.valueOf(dave));
    assertThat(data.get(0)).containsEntry("online", true);
    assertThat(data.get(1))
        .containsEntry("online", false)
        .containsEntry("lastSeenAt", SEEN.toString());
  }

  @Test
  void emptyIds_is400() throws Exception {
    pull(alice, "").andExpect(status().isBadRequest());
  }

  @Test
  void missingIds_is400() throws Exception {
    mvc.perform(get("/api/v1/presence").header(AUTHORIZATION, bearer(alice)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void moreThan20Ids_is400() throws Exception {
    String ids =
        LongStream.rangeClosed(1, 21).mapToObj(String::valueOf).collect(Collectors.joining(","));

    pull(alice, ids).andExpect(status().isBadRequest());
  }

  @Test
  void nonNumericId_is400() throws Exception {
    pull(alice, "abc").andExpect(status().isBadRequest());
  }

  @Test
  void withoutToken_is401() throws Exception {
    mvc.perform(get("/api/v1/presence").param("userIds", String.valueOf(bob)))
        .andExpect(status().isUnauthorized());
  }

  /** 60 pulls a minute per user, then 429 + Retry-After. */
  @Test
  void overTheBudget_is429WithRetryAfter() throws Exception {
    List<Integer> statuses = new ArrayList<>();
    MvcResult firstRefused = null;
    // 70, not 61: refill may return a token while these run.
    for (int i = 0; i < 70; i++) {
      MvcResult result = pull(alice, String.valueOf(bob)).andReturn();
      statuses.add(result.getResponse().getStatus());
      if (firstRefused == null && result.getResponse().getStatus() == 429) {
        firstRefused = result;
      }
    }

    assertThat(statuses.subList(0, 60)).containsOnly(200);
    assertThat(firstRefused).as("no 429 in 70 pulls").isNotNull();
    assertThat(Integer.parseInt(firstRefused.getResponse().getHeader(RETRY_AFTER))).isPositive();
    assertThat(firstRefused.getResponse().getContentAsString())
        .contains(ErrorCode.RATE_LIMITED.code());
  }

  // ---- helpers ---------------------------------------------------------------------------------

  private ResultActions pull(long caller, String userIds) throws Exception {
    return mvc.perform(
        get("/api/v1/presence").param("userIds", userIds).header(AUTHORIZATION, bearer(caller)));
  }

  private String bearer(long user) {
    return "Bearer " + tokenIssuer.issue(userPort.findById(user).orElseThrow()).accessToken();
  }

  private long user() {
    String name = "u" + UUID.randomUUID().toString().substring(0, 8);
    return jdbc.queryForObject(
        """
        insert into app_user (id, user_name, email, role, status, token_version)
        values (nextval('app_user_seq'), ?, ?, 'USER', 'ACTIVE', 0) returning id
        """,
        Long.class,
        name,
        name + "@test.dev");
  }

  private void channel(long... members) {
    long id =
        jdbc.queryForObject(
            """
            insert into channel (id, name, boundary, total_of_members, channel_type, last_seq)
            values (nextval('channel_seq'), 'presence-it', 'PRIVATE', ?, 'LOUNGE', 0) returning id
            """,
            Long.class,
            members.length);
    for (long user : members) {
      jdbc.update(
          """
          insert into member (id, user_id, channel_id, role, joined_time)
          values (nextval('member_seq'), ?, ?, 'MEMBER', now())
          """,
          user,
          id);
    }
  }

  /** Uncapped add; true if the user became online. */
  private static boolean touch(PresencePort port, Long userId, String connId, Duration ttl) {
    return port.addConnection(userId, connId, ttl, Integer.MAX_VALUE) == ConnectOutcome.ONLINE;
  }
}
