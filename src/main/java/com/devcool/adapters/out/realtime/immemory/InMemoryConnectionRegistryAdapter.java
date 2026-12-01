package com.devcool.adapters.out.realtime.immemory;

import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class InMemoryConnectionRegistryAdapter implements ConnectionRegistryPort {
  private final Map<String, Long> connectionToUser = new ConcurrentHashMap<>();
  private final Map<Long, Set<String>> channelToConnections = new ConcurrentHashMap<>();

  @Override
  public void registerConnection(String connectionId, Long userId) {
    connectionToUser.put(connectionId, userId);
  }

  @Override
  public Set<Long> removeConnection(String connectionId) {
    if (connectionId == null) {
      return Set.of();
    }
    connectionToUser.remove(connectionId);
    Set<Long> left = new HashSet<>();
    channelToConnections.forEach(
        (channelId, connections) -> {
          if (connections.remove(connectionId)) {
            left.add(channelId);
          }
        });
    return left;
  }

  @Override
  public Long getUserId(String connectionId) {
    return connectionToUser.get(connectionId);
  }

  @Override
  public boolean subscribe(String connectionId, Long channelId) {
    if (!connectionToUser.containsKey(connectionId)) {
      return false;
    }
    Set<String> connections =
        channelToConnections.computeIfAbsent(channelId, k -> ConcurrentHashMap.newKeySet());
    boolean added = connections.add(connectionId);
    // Raced with removeConnection (it clears connectionToUser first): undo our add. If the undo
    // finds nothing, removeConnection already removed it and reports that channel, so the add
    // still counts.
    if (added && !connectionToUser.containsKey(connectionId) && connections.remove(connectionId)) {
      return false;
    }
    return added;
  }

  @Override
  public boolean unsubscribe(String connectionId, Long channelId) {
    Set<String> connections = channelToConnections.get(channelId);
    return connections != null && connections.remove(connectionId);
  }

  @Override
  public int unsubscribeUser(Long userId, Long channelId) {
    Set<String> connections = channelToConnections.get(channelId);
    if (connections == null) {
      return 0;
    }
    int removed = 0;
    for (String connection : connections) {
      // remove() is the arbiter: a concurrent removeConnection counts it instead.
      if (Objects.equals(userId, connectionToUser.get(connection))
          && connections.remove(connection)) {
        removed++;
      }
    }
    return removed;
  }

  @Override
  public Set<String> getConnectionsByChannel(Long channelId) {
    return Set.copyOf(channelToConnections.getOrDefault(channelId, Set.of()));
  }
}
