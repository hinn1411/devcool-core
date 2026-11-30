package com.devcool.domain.chat.port.out;

import java.util.Set;

/**
 * This node's connections and their channels. Mutations report what they actually changed, so the
 * caller can keep the backplane's per-channel reference count exact (P4-T08).
 */
public interface ConnectionRegistryPort {
  void registerConnection(String connectionId, Long userId);

  /** Returns the channels the connection was removed from. */
  Set<Long> removeConnection(String connectionId);

  Long getUserId(String connectionId);

  /** Returns true if the connection was added (live and not already in the channel). */
  boolean subscribe(String connectionId, Long channelId);

  /** Returns true if the connection was in the channel. */
  boolean unsubscribe(String connectionId, Long channelId);

  /**
   * Drops every connection of {@code userId} from the channel (removed or left). Returns how many.
   */
  int unsubscribeUser(Long userId, Long channelId);

  Set<String> getConnectionsByChannel(Long channelId);
}
