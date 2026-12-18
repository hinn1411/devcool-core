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
import com.devcool.adapters.in.websocket.session.FrameWriter;
import com.devcool.adapters.in.websocket.session.Heartbeats;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.common.RateLimitedException;
import java.time.Duration;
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
  @Mock private Heartbeats heartbeats;

  private PingAction action;

  @BeforeEach
  void setUp() {
    action = new PingAction(writer, ping, heartbeats);
    when(session.getId()).thenReturn("conn-1");
  }

  @Test
  void ping_takesTheConnectionBudget_thenPongs() throws Exception {
    action.handle(session, PING);

    verify(ping).ping("conn-1");
    verify(writer).ack(session, "c-1", "PONG");
    verify(heartbeats).beat(session);
  }

  @Test
  void overBudget_throws_withoutPongOrHeartbeat() throws Exception {
    doThrow(new RateLimitedException(Duration.ofSeconds(1))).when(ping).ping("conn-1");

    assertThatThrownBy(() -> action.handle(session, PING)).isInstanceOf(RateLimitedException.class);

    verify(writer, never()).ack(any(), anyString(), any());
    verifyNoInteractions(heartbeats);
  }
}
