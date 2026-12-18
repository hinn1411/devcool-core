package com.devcool.adapters.in.websocket.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.devcool.adapters.in.websocket.security.AuthHandshakeInterceptor;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

/** #1 (review): a socket counts toward the cap only while it PINGs. */
@ExtendWith(MockitoExtension.class)
class HeartbeatsTest {

  private static final long T0 = 1_000_000L;

  @Mock private PresenceUseCase presence;
  @Mock private Clock clock;
  @Mock private WebSocketSession session;

  private Heartbeats heartbeats;

  @BeforeEach
  void setUp() {
    heartbeats = new Heartbeats(presence, clock);
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(AuthHandshakeInterceptor.ATTR_USER_ID, 7L);
    lenient().when(session.getAttributes()).thenReturn(attributes);
    lenient().when(session.getId()).thenReturn("conn-1");
  }

  @Test
  void missed_onlyAfterTheLiveTtlWithoutAPing() {
    when(clock.millis()).thenReturn(T0, T0 + 60_000, T0 + 60_001);
    heartbeats.start(session);

    assertThat(heartbeats.missed(session)).isFalse();
    assertThat(heartbeats.missed(session)).isTrue();
  }

  @Test
  void beat_live_restartsTheClock() throws Exception {
    when(presence.heartbeat(7L, "conn-1")).thenReturn(true);
    when(clock.millis()).thenReturn(T0, T0 + 50_000, T0 + 100_000);
    heartbeats.start(session);

    heartbeats.beat(session);

    assertThat(heartbeats.missed(session)).isFalse();
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void beat_overTheCap_closes1008() throws Exception {
    when(presence.heartbeat(7L, "conn-1")).thenReturn(false);

    heartbeats.beat(session);

    verify(session).close(CloseCodes.TOO_MANY_CONNECTIONS);
  }

  @Test
  void neverStarted_isNotMissed() {
    assertThat(heartbeats.missed(session)).isFalse();
  }
}
