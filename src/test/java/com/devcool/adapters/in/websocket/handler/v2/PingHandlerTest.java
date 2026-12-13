package com.devcool.adapters.in.websocket.handler.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** PING → one PONG with the same reqId, never a close (P4-T03). */
@ExtendWith(MockitoExtension.class)
class PingHandlerTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Mock private WebSocketSession session;
  @Mock private PresenceUseCase presence;
  @Mock private PingUseCase ping;

  private FrameDispatcher dispatcher;

  @BeforeEach
  void setUp() {
    FrameWriter writer = new FrameWriter(objectMapper);
    dispatcher =
        new FrameDispatcher(objectMapper, writer, List.of(new PingHandler(writer, ping, presence)));
    lenient().when(session.getId()).thenReturn("conn-1");
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(AuthHandshakeInterceptor.ATTR_USER_ID, 7L);
    lenient().when(session.getAttributes()).thenReturn(attributes);
  }

  /** P4-T10 #5: a PING keeps this connection live. */
  @Test
  void ping_refreshesPresenceOfThisConnection() throws Exception {
    dispatch("{\"v\":2,\"type\":\"PING\",\"reqId\":\"p-1\"}");

    verify(presence).heartbeat(7L, "conn-1");
  }

  @Test
  void ping_repliesOnePongWithTheReqId_andKeepsTheSocketOpen() throws Exception {
    dispatch("{\"v\":2,\"type\":\"PING\",\"reqId\":\"p-1\"}");

    JsonNode reply = onlyReply();
    assertThat(reply.path("v").asInt()).isEqualTo(2);
    assertThat(reply.path("type").asText()).isEqualTo("PONG");
    assertThat(reply.path("reqId").asText()).isEqualTo("p-1");
    verify(session, never()).close(any(CloseStatus.class));
  }

  /** P4-T13 #2: over the PING budget → NACK RATE_LIMITED{retryAfterMs}, no PONG, no heartbeat. */
  @Test
  void throttledPing_nacksRateLimitedWithTheWait_withoutPongOrHeartbeat() throws Exception {
    doThrow(new RateLimitedException(Duration.ofMillis(4200))).when(ping).ping(7L, "conn-1");

    dispatch("{\"v\":2,\"type\":\"PING\",\"reqId\":\"p-1\"}");

    JsonNode reply = onlyReply();
    assertThat(reply.path("type").asText()).isEqualTo("NACK");
    assertThat(reply.path("reqId").asText()).isEqualTo("p-1");
    assertThat(reply.path("payload").path("code").asText()).isEqualTo("RATE_LIMITED");
    assertThat(reply.path("payload").path("retryAfterMs").asLong()).isEqualTo(4200L);
    verifyNoInteractions(presence);
  }

  /** P4-T13 #2: the budget is taken per connection, before the PONG. */
  @Test
  void ping_takesTheConnectionBudget() throws Exception {
    dispatch("{\"v\":2,\"type\":\"PING\",\"reqId\":\"p-1\"}");

    verify(ping).ping(7L, "conn-1");
  }

  /** Brief decision: reqId is required (ADR-0005 rule 1). */
  @Test
  void pingWithoutReqId_nacksInvalid() throws Exception {
    dispatch("{\"v\":2,\"type\":\"PING\"}");

    JsonNode reply = onlyReply();
    assertThat(reply.path("type").asText()).isEqualTo("NACK");
    assertThat(reply.path("payload").path("code").asText()).isEqualTo("INVALID");
    assertThat(reply.hasNonNull("reqId")).isFalse();
  }

  private void dispatch(String json) throws Exception {
    dispatcher.dispatch(session, objectMapper.readTree(json));
  }

  private JsonNode onlyReply() throws Exception {
    ArgumentCaptor<TextMessage> sent = ArgumentCaptor.forClass(TextMessage.class);
    verify(session).sendMessage(sent.capture());
    return objectMapper.readTree(sent.getValue().getPayload());
  }
}
