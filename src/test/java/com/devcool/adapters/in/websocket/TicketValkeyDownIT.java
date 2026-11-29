package com.devcool.adapters.in.websocket;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devcool.adapters.in.web.dto.request.RegisterUserRequest;
import com.devcool.domain.auth.port.out.TokenIssuerPort;
import com.devcool.domain.user.port.out.UserPort;
import com.devcool.support.PostgresTestContainer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Valkey down: issuing and redeeming a ticket answer 503, so the client retries instead of logging
 * in again (P4-T06). Same properties as {@code ValkeyUnavailableIT}, so the context is shared.
 */
@SpringBootTest(
    properties = {
      "spring.data.redis.host=127.0.0.1",
      "spring.data.redis.port=1",
      "devcool.test.context=valkey-down"
    })
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ImportTestcontainers(PostgresTestContainer.class)
class TicketValkeyDownIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired TokenIssuerPort tokenIssuer;
  @Autowired UserPort userPort;

  @Test
  void issueReturns503() throws Exception {
    mvc.perform(post("/api/v1/ws/ticket").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isServiceUnavailable());
  }

  /** The interceptors run before the upgrade, so MockMvc sees the handshake's status. */
  @Test
  void handshakeReturns503() throws Exception {
    mvc.perform(get("/ws").queryParam("ticket", "x".repeat(43)))
        .andExpect(status().isServiceUnavailable());
  }

  private String token() throws Exception {
    String username = "vd_" + UUID.randomUUID().toString().substring(0, 10);
    var request =
        new RegisterUserRequest(username, "Secret#123", username + "@test.dev", "Valkey Down");
    MvcResult registered =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();
    Long id =
        ((Number) JsonPath.read(registered.getResponse().getContentAsString(), "$.data.userId"))
            .longValue();
    return tokenIssuer.issue(userPort.findById(id).orElseThrow()).accessToken();
  }
}
