package com.devcool.application.service.chat;

import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Every change to this node's channel subscriptions goes through here: the registry first, then the
 * backplane once per connection that actually joined or left, so its reference count stays exact.
 */
@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class LocalChannelSubscriptions {

  private final ConnectionRegistryPort connectionRegistryPort;
  private final RealtimeBackplanePort realtimeBackplanePort;

  public void subscribe(String connectionId, Long channelId) {
    if (connectionRegistryPort.subscribe(connectionId, channelId)) {
      realtimeBackplanePort.subscribe(channelId);
    }
  }

  public void unsubscribe(String connectionId, Long channelId) {
    if (connectionRegistryPort.unsubscribe(connectionId, channelId)) {
      realtimeBackplanePort.unsubscribe(channelId);
    }
  }

  /** The connection closed: it leaves every channel it was in. */
  public void removeConnection(String connectionId) {
    connectionRegistryPort
        .removeConnection(connectionId)
        .forEach(realtimeBackplanePort::unsubscribe);
  }

  /** The user was removed or left: every one of their connections leaves the channel. */
  public void unsubscribeUser(Long userId, Long channelId) {
    int removed = connectionRegistryPort.unsubscribeUser(userId, channelId);
    for (int i = 0; i < removed; i++) {
      realtimeBackplanePort.unsubscribe(channelId);
    }
  }
}
