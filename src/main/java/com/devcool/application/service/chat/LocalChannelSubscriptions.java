package com.devcool.application.service.chat;

import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * The only way to change this node's channel subscriptions. Invariant: one backplane ref per
 * registry membership. A per-channel lock spans the registry change and its backplane call, so a
 * racing disconnect can't unsubscribe before the matching subscribe.
 */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class LocalChannelSubscriptions {

  private static final int STRIPES = 64;

  private final ConnectionRegistryPort connectionRegistryPort;
  private final RealtimeBackplanePort realtimeBackplanePort;

  // ReentrantLock, not synchronized: a JDK 21 virtual thread pins its carrier inside synchronized.
  private final ReentrantLock[] locks = new ReentrantLock[STRIPES];

  public LocalChannelSubscriptions(
      ConnectionRegistryPort connectionRegistryPort, RealtimeBackplanePort realtimeBackplanePort) {
    this.connectionRegistryPort = connectionRegistryPort;
    this.realtimeBackplanePort = realtimeBackplanePort;
    for (int i = 0; i < STRIPES; i++) {
      locks[i] = new ReentrantLock();
    }
  }

  public void subscribe(String connectionId, Long channelId) {
    withLock(
        channelId,
        () -> {
          if (connectionRegistryPort.subscribe(connectionId, channelId)) {
            realtimeBackplanePort.subscribe(channelId);
          }
        });
  }

  public void unsubscribe(String connectionId, Long channelId) {
    withLock(
        channelId,
        () -> {
          if (connectionRegistryPort.unsubscribe(connectionId, channelId)) {
            realtimeBackplanePort.unsubscribe(channelId);
          }
        });
  }

  /** The connection closed: it leaves every channel it was in. */
  public void removeConnection(String connectionId) {
    for (Long channelId : connectionRegistryPort.removeConnection(connectionId)) {
      withLock(channelId, () -> realtimeBackplanePort.unsubscribe(channelId));
    }
  }

  /** The user was removed or left: each of their connections leaves the channel. */
  public void unsubscribeUser(Long userId, Long channelId) {
    int removed = connectionRegistryPort.unsubscribeUser(userId, channelId);
    for (int i = 0; i < removed; i++) {
      withLock(channelId, () -> realtimeBackplanePort.unsubscribe(channelId));
    }
  }

  private void withLock(Long channelId, Runnable action) {
    ReentrantLock lock = locks[Math.floorMod(Long.hashCode(channelId), STRIPES)];
    lock.lock();
    try {
      action.run();
    } finally {
      lock.unlock();
    }
  }
}
