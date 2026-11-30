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
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  public void unsubscribe(String connectionId, Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  /** The connection closed: it leaves every channel it was in. */
  public void removeConnection(String connectionId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  /** The user was removed or left: every one of their connections leaves the channel. */
  public void unsubscribeUser(Long userId, Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }
}
