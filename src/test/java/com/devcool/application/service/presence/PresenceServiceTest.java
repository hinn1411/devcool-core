package com.devcool.application.service.presence;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.port.out.PresencePort;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T10 slice B: Done when #1, #2, #5 (service half) and #7. */
@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

  private static final Long USER = 7L;
  private static final String CONN = "conn-1";
  private static final Duration TTL = Duration.ofSeconds(60);

  @Mock private PresencePort presencePort;
  @Mock private MemberPort memberPort;
  @Mock private ChannelEventPublisher eventPublisher;
  @InjectMocks private PresenceService service;

  // ---- #1 online push to small channels ----

  @Test
  void connected_firstConnection_publishesOnlineToEachSmallChannel() {
    when(presencePort.touchConnection(USER, CONN, TTL)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L, 43L));

    service.connected(USER, CONN);

    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(42L, USER), CONN);
    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(43L, USER), CONN);
  }

  // ---- #2 second tab / one of two closes ----

  @Test
  void connected_notFirst_publishesNothing() {
    when(presencePort.touchConnection(USER, CONN, TTL)).thenReturn(false);

    service.connected(USER, CONN);

    verifyNoInteractions(memberPort, eventPublisher);
  }

  @Test
  void disconnected_oneOfTwo_publishesNothing() {
    when(presencePort.removeConnection(USER, CONN)).thenReturn(false);

    service.disconnected(USER, CONN);

    verify(presencePort).removeConnection(USER, CONN);
    verifyNoInteractions(memberPort, eventPublisher);
  }

  // ---- #5 heartbeat ----

  @Test
  void heartbeat_refreshesWithTheTtl() {
    service.heartbeat(USER, CONN);

    verify(presencePort).touchConnection(USER, CONN, TTL);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void heartbeat_revivingAnExpiredUser_publishesOnline() {
    when(presencePort.touchConnection(USER, CONN, TTL)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(USER, 50)).thenReturn(List.of(42L));

    service.heartbeat(USER, CONN);

    verify(eventPublisher).publishAfterCommit(PresenceEvent.online(42L, USER), CONN);
  }

  // ---- #7 Valkey down: degrade, never throw ----

  @Test
  void connected_valkeyDown_doesNotThrow() {
    when(presencePort.touchConnection(anyLong(), anyString(), any()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(() -> service.connected(USER, CONN)).doesNotThrowAnyException();
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void heartbeat_valkeyDown_doesNotThrow() {
    when(presencePort.touchConnection(anyLong(), anyString(), any()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(() -> service.heartbeat(USER, CONN)).doesNotThrowAnyException();
  }

  @Test
  void disconnected_valkeyDown_doesNotThrow() {
    when(presencePort.removeConnection(anyLong(), anyString()))
        .thenThrow(new ServiceUnavailableException("down", null));

    assertThatCode(() -> service.disconnected(USER, CONN)).doesNotThrowAnyException();
  }

  @Test
  void connected_memberLookupFails_doesNotThrow() {
    when(presencePort.touchConnection(USER, CONN, TTL)).thenReturn(true);
    when(memberPort.findSmallChannelIdsOfUser(anyLong(), anyInt()))
        .thenThrow(new IllegalStateException("db down"));

    assertThatCode(() -> service.connected(USER, CONN)).doesNotThrowAnyException();
    verifyNoInteractions(eventPublisher);
  }
}
