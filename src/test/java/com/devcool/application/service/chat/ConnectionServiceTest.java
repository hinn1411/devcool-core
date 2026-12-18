package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.port.in.command.ConnectCommand;
import com.devcool.domain.chat.port.in.command.DisconnectCommand;
import com.devcool.domain.chat.port.in.command.SubscribeCommand;
import com.devcool.domain.chat.port.in.command.UnsubscribeCommand;
import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.common.ForbiddenException;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T13b: #4 a refused connection is never registered; #5 SUBSCRIBE budget before membership. */
@ExtendWith(MockitoExtension.class)
class ConnectionServiceTest {

  @Mock private ChannelAuthorizer channelAuthorizer;
  @Mock private ConnectionRegistryPort connectionRegistryPort;
  @Mock private LocalChannelSubscriptions localChannelSubscriptions;
  @Mock private PresenceUseCase presence;
  @Mock private RateLimitPort rateLimitPort;
  @InjectMocks private ConnectionService service;

  @Test
  void connect_registersTheConnectionForItsUser() {
    when(presence.connected(7L, "conn-1")).thenReturn(true);

    assertThat(service.connect(new ConnectCommand("conn-1", 7L))).isTrue();

    verify(connectionRegistryPort).registerConnection("conn-1", 7L);
  }

  @Test
  void disconnect_removesTheConnectionFromEveryChannel() {
    service.disconnect(new DisconnectCommand("conn-1"));

    verify(localChannelSubscriptions).removeConnection("conn-1");
  }

  /** P4-T10: every open socket counts towards the user's presence. */
  @Test
  void connect_tracksPresence() {
    service.connect(new ConnectCommand("conn-1", 7L));

    verify(presence).connected(7L, "conn-1");
  }

  /** P4-T10: the user is read before the registry forgets the connection. */
  @Test
  void disconnect_tracksPresenceForTheConnectionsUser() {
    when(connectionRegistryPort.getUserId("conn-1")).thenReturn(7L);

    service.disconnect(new DisconnectCommand("conn-1"));

    verify(presence).disconnected(7L, "conn-1");
  }

  /** P4-T10: a second cleanup of the same socket (error, then close) is a no-op for presence. */
  @Test
  void disconnect_unknownConnection_skipsPresence() {
    when(connectionRegistryPort.getUserId("conn-1")).thenReturn(null);

    service.disconnect(new DisconnectCommand("conn-1"));

    verify(localChannelSubscriptions).removeConnection("conn-1");
    verifyNoInteractions(presence);
  }

  @Test
  void subscribe_member_addsTheConnectionToTheChannel() {
    service.subscribe(new SubscribeCommand("conn-1", 7L, 42L));

    verify(channelAuthorizer).requireMember(42L, 7L);
    verify(localChannelSubscriptions).subscribe("conn-1", 42L);
  }

  @Test
  void subscribe_nonMember_isRejectedAndSubscribesNothing() {
    doThrow(new ForbiddenException("Not a member")).when(channelAuthorizer).requireMember(42L, 7L);

    assertThatThrownBy(() -> service.subscribe(new SubscribeCommand("conn-1", 7L, 42L)))
        .isInstanceOf(ForbiddenException.class);
    verifyNoInteractions(connectionRegistryPort, localChannelSubscriptions);
  }

  @Test
  void unsubscribe_dropsOnlyThisConnectionFromTheChannel() {
    service.unsubscribe(new UnsubscribeCommand("conn-1", 42L));

    verify(localChannelSubscriptions).unsubscribe("conn-1", 42L);
    verifyNoMoreInteractions(localChannelSubscriptions);
    verifyNoInteractions(connectionRegistryPort);
    verifyNoInteractions(channelAuthorizer);
  }

  @Test
  void connect_atTheCap_isRefused_andRegistersNothing() {
    when(presence.connected(7L, "conn-1")).thenReturn(false);

    assertThat(service.connect(new ConnectCommand("conn-1", 7L))).isFalse();
    verifyNoInteractions(connectionRegistryPort);
  }

  @Test
  void subscribe_takesTheBudgetOfTheConnection() {
    service.subscribe(new SubscribeCommand("conn-1", 7L, 42L));

    verify(rateLimitPort).tryAcquire(RateLimitPolicy.SUBSCRIBE_CONNECTION, "conn-1");
  }

  @Test
  void subscribe_overBudget_isRateLimited_beforeTheMembershipQuery() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.SUBSCRIBE_CONNECTION, "conn-1"))
        .thenReturn(Optional.of(Duration.ofMillis(200)));

    assertThatThrownBy(() -> service.subscribe(new SubscribeCommand("conn-1", 7L, 42L)))
        .isInstanceOf(RateLimitedException.class);
    verifyNoInteractions(channelAuthorizer, localChannelSubscriptions);
  }

  /** A reconnect gets a fresh connection bucket; the user's bucket bounds the total. */
  @Test
  void subscribe_alsoTakesTheBudgetOfTheUser() {
    service.subscribe(new SubscribeCommand("conn-1", 7L, 42L));

    verify(rateLimitPort).tryAcquire(RateLimitPolicy.SUBSCRIBE_USER, "7");
  }

  @Test
  void subscribe_userOverBudget_isRateLimited_beforeTheMembershipQuery() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.SUBSCRIBE_CONNECTION, "conn-1"))
        .thenReturn(Optional.empty());
    when(rateLimitPort.tryAcquire(RateLimitPolicy.SUBSCRIBE_USER, "7"))
        .thenReturn(Optional.of(Duration.ofMillis(200)));

    assertThatThrownBy(() -> service.subscribe(new SubscribeCommand("conn-1", 7L, 42L)))
        .isInstanceOf(RateLimitedException.class);
    verifyNoInteractions(channelAuthorizer, localChannelSubscriptions);
  }
}
