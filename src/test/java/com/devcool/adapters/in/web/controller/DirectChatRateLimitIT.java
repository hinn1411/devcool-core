package com.devcool.adapters.in.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.devcool.domain.common.ErrorCode;
import com.devcool.support.AbstractWsIT;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

/** 20 new DMs an hour per user; reopening an existing DM is free. */
class DirectChatRateLimitIT extends AbstractWsIT {

  @Test
  void overTheNewDmBudget_is429WithRetryAfter_butExistingDmStillOpens() throws Exception {
    Account alice = signUp("dmrl");
    Account bob = signUp("dmrl");
    Account carol = signUp("dmrl");

    assertThat(openDirect(alice, bob.id()).getStatus()).isEqualTo(201);
    // Probing unknown ids spends the rest of the 20 (refill is 1 per 3 min).
    for (long i = 1; i <= 19; i++) {
      assertThat(openDirect(alice, Long.MAX_VALUE - i).getStatus()).isEqualTo(404);
    }

    MockHttpServletResponse refused = openDirect(alice, carol.id());
    assertThat(refused.getStatus()).isEqualTo(429);
    assertThat(Integer.parseInt(refused.getHeader(HttpHeaders.RETRY_AFTER))).isPositive();
    assertThat(refused.getContentAsString()).contains(ErrorCode.RATE_LIMITED.code());

    assertThat(openDirect(alice, bob.id()).getStatus()).isEqualTo(200);
  }

  private MockHttpServletResponse openDirect(Account caller, Long userId) throws Exception {
    return mvc.perform(
            post("/api/v1/channels/direct")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + caller.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", userId))))
        .andReturn()
        .getResponse();
  }
}
