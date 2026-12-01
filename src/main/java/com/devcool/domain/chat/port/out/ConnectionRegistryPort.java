package com.devcool.domain.chat.port.out;

import java.util.Set;

/** This node's connections and channels. Mutations return what they changed (exact ref count). */
public interface ConnectionRegistryPort {
  void registerConnection(String connectionId, Long userId);

  /** Returns the channels the connection was removed from. */
  Set<Long> removeConnection(String connectionId);

  Long getUserId(String connectionId);

  /** True if added (connection live, not already in the channel). */
  boolean subscribe(String connectionId, Long channelId);

  /** True if the connection was in the channel. */
  boolean unsubscribe(String connectionId, Long channelId);

  /** Drops every connection of {@code userId} from the channel; returns how many. */
  int unsubscribeUser(Long userId, Long channelId);

  Set<String> getConnectionsByChannel(Long channelId);
}
