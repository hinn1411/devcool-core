package com.devcool.application.service.chat;

import com.devcool.application.service.RateLimits;
import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.port.in.ChannelSubscriptionUseCase;
import com.devcool.domain.chat.port.in.ConnectionLifecycleUseCase;
import com.devcool.domain.chat.port.in.command.ConnectCommand;
import com.devcool.domain.chat.port.in.command.DisconnectCommand;
import com.devcool.domain.chat.port.in.command.SubscribeCommand;
import com.devcool.domain.chat.port.in.command.UnsubscribeCommand;
import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.presence.port.in.PresenceUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class ConnectionService implements ConnectionLifecycleUseCase, ChannelSubscriptionUseCase {

  private final ChannelAuthorizer channelAuthorizer;
  private final ConnectionRegistryPort connectionRegistryPort;
  private final LocalChannelSubscriptions localChannelSubscriptions;
  private final PresenceUseCase presence;
  private final RateLimitPort rateLimitPort;

  @Override
  public boolean connect(ConnectCommand command) {
    if (!presence.connected(command.userId(), command.connectionId())) {
      return false;
    }
    connectionRegistryPort.registerConnection(command.connectionId(), command.userId());
    return true;
  }

  @Override
  public void disconnect(DisconnectCommand command) {
    // Read before the registry forgets it; null: already cleaned up (error, then close).
    Long userId = connectionRegistryPort.getUserId(command.connectionId());
    localChannelSubscriptions.removeConnection(command.connectionId());
    if (userId != null) {
      presence.disconnected(userId, command.connectionId());
    }
  }

  /** No transaction: a slow Valkey must not hold a DB connection. */
  @Override
  public void subscribe(SubscribeCommand command) {
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.SUBSCRIBE_CONNECTION, command.connectionId());
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.SUBSCRIBE_USER, command.userId());
    // Validate channel status later
    channelAuthorizer.requireMember(command.channelId(), command.userId());
    localChannelSubscriptions.subscribe(command.connectionId(), command.channelId());
  }

  @Override
  public void unsubscribe(UnsubscribeCommand command) {
    localChannelSubscriptions.unsubscribe(command.connectionId(), command.channelId());
  }
}
