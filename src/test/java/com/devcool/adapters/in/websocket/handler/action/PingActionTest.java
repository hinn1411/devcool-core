package com.devcool.adapters.in.websocket.handler.action;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.adapters.in.websocket.dto.ClientFrame;
import com.devcool.adapters.in.websocket.dto.FrameType;
import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.WebSocketSession;

/** Legacy v1 PING shares the v2 budget. */
@ExtendWith(MockitoExtension.class)
class PingActionTest {

  private static final ClientFrame PING =
      new ClientFrame(FrameType.PING, null, null, null, "c-1", null);

  @Mock private WebSocketSession session;
  @Mock private FrameWriter writer;
  @Mock private PingUseCase ping;
  @Mock private PresenceUseCase presence;

  private PingAction action;

  @BeforeEach
  void setUp() {
    action = new PingAction(writer, ping, presence);
    when(session.getId()).thenReturn("conn-1");
  }

  @Test
  void ping_takesTheConnectionBudget_thenPongs() throws Exception {
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(AuthHandshakeInterceptor.ATTR_USER_ID, 7L);
    when(session.getAttributes()).thenReturn(attributes);

    action.handle(session, PING);

    verify(ping).ping("conn-1");
    verify(writer).ack(session, "c-1", "PONG");
    verify(presence).heartbeat(7L, "conn-1");
  }

  @Test
  void overBudget_throws_withoutPongOrHeartbeat() throws Exception {
    doThrow(new RateLimitedException(Duration.ofSeconds(1))).when(ping).ping("conn-1");

    assertThatThrownBy(() -> action.handle(session, PING)).isInstanceOf(RateLimitedException.class);

    verify(writer, never()).ack(any(), anyString(), any());
    verifyNoInteractions(presence);
  }
}
