package com.devcool.adapters.out.realtime.immemory;

import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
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
    for (Set<String> connections : channelToConnections.values()) {
      connections.remove(connectionId);
    }
    return Set.of(); // Red stub (P4-T08)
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
    connections.add(connectionId);
    // Raced with removeConnection (it clears connectionToUser first): undo.
    if (!connectionToUser.containsKey(connectionId)) {
      connections.remove(connectionId);
    }
    return false; // Red stub (P4-T08)
  }

  @Override
  public boolean unsubscribe(String connectionId, Long channelId) {
    Set<String> connections = channelToConnections.get(channelId);
    if (connections != null) {
      connections.remove(connectionId);
    }
    return false; // Red stub (P4-T08)
  }

  @Override
  public int unsubscribeUser(Long userId, Long channelId) {
    Set<String> connections = channelToConnections.get(channelId);
    if (connections != null) {
      connections.removeIf(connection -> Objects.equals(userId, connectionToUser.get(connection)));
    }
    return 0; // Red stub (P4-T08)
  }

  @Override
  public Set<String> getConnectionsByChannel(Long channelId) {
    return Set.copyOf(channelToConnections.getOrDefault(channelId, Set.of()));
  }
}
