package com.devcool.adapters.in.websocket.handler.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.devcool.domain.chat.port.in.TypingUseCase;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.member.exception.MemberNotFoundException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

/** v2 TYPING (P4-T12 D1): no reqId → never a reply; a reqId → exactly one ACK or NACK. */
@ExtendWith(MockitoExtension.class)
class TypingHandlerTest {

  private static final TypingCommand COMMAND =
      new TypingCommand(V2Harness.CONNECTION, 42L, V2Harness.USER);
  private static final String NO_REQ_ID = "{\"v\":2,\"type\":\"TYPING\",\"channelId\":42}";
  private static final String WITH_REQ_ID =
      "{\"v\":2,\"type\":\"TYPING\",\"reqId\":\"t-1\",\"channelId\":42}";

  @Mock private WebSocketSession session;
  @Mock private TypingUseCase typingUseCase;

  private V2Harness harness;

  @BeforeEach
  void setUp() {
    harness = new V2Harness(session, writer -> new TypingHandler(writer, typingUseCase));
  }

  // ---- Done when #4: no reqId → no frame back ----

  @Test
  void withoutReqId_callsTheUseCaseAsTheSessionUser_andRepliesNothing() throws Exception {
    harness.dispatch(NO_REQ_ID);

    verify(typingUseCase).typing(COMMAND);
    assertNothingSent();
  }

  @Test
  void withoutReqId_throttled_repliesNothing() throws Exception {
    doThrow(new RateLimitedException(Duration.ofMillis(1500))).when(typingUseCase).typing(COMMAND);

    harness.dispatch(NO_REQ_ID);

    assertNothingSent();
  }

  @Test
  void withoutReqId_byNonMember_repliesNothing() throws Exception {
    doThrow(new MemberNotFoundException(V2Harness.USER)).when(typingUseCase).typing(COMMAND);

    harness.dispatch(NO_REQ_ID);

    assertNothingSent();
  }

  @Test
  void withoutReqId_unexpectedFailure_repliesNothing() throws Exception {
    doThrow(new IllegalStateException("valkey down")).when(typingUseCase).typing(COMMAND);

    harness.dispatch(NO_REQ_ID);

    assertNothingSent();
  }

  @Test
  void withoutReqId_orChannelId_repliesNothing_andCallsNoUseCase() throws Exception {
    harness.dispatch("{\"v\":2,\"type\":\"TYPING\"}");

    verifyNoInteractions(typingUseCase);
    assertNothingSent();
  }

  /** Review #3: a non-text reqId counts as missing everywhere, so no ACK either. */
  @Test
  void withNonTextReqId_isFireAndForget() throws Exception {
    harness.dispatch("{\"v\":2,\"type\":\"TYPING\",\"reqId\":5,\"channelId\":42}");

    verify(typingUseCase).typing(COMMAND);
    assertNothingSent();
  }

  // ---- Done when #5: a reqId → exactly one reply ----

  @Test
  void withReqId_callsTheUseCase_andAcks() throws Exception {
    harness.dispatch(WITH_REQ_ID);

    verify(typingUseCase).typing(COMMAND);
    JsonNode ack = harness.onlyReply();
    assertThat(ack.path("type").asText()).isEqualTo("ACK");
    assertThat(ack.path("reqId").asText()).isEqualTo("t-1");
  }

  @Test
  void withReqId_throttled_nacksRateLimitedWithRetryAfterMs() throws Exception {
    doThrow(new RateLimitedException(Duration.ofMillis(1500))).when(typingUseCase).typing(COMMAND);

    harness.dispatch(WITH_REQ_ID);

    JsonNode nack = harness.onlyReply();
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo("t-1");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("RATE_LIMITED");
    assertThat(nack.path("payload").path("retryAfterMs").asLong()).isEqualTo(1500L);
  }

  /** Negative authz. */
  @Test
  void withReqId_byNonMember_nacksForbidden() throws Exception {
    doThrow(new MemberNotFoundException(V2Harness.USER)).when(typingUseCase).typing(COMMAND);

    harness.dispatch(WITH_REQ_ID);

    JsonNode nack = harness.onlyReply();
    assertThat(nack.path("type").asText()).isEqualTo("NACK");
    assertThat(nack.path("reqId").asText()).isEqualTo("t-1");
    assertThat(nack.path("payload").path("code").asText()).isEqualTo("FORBIDDEN");
    assertThat(nack.path("payload").has("retryAfterMs")).isFalse();
  }

  private void assertNothingSent() throws Exception {
    verify(session, never()).sendMessage(any());
    verify(session, never()).close(any(CloseStatus.class));
  }
}
