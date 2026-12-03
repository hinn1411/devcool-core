package com.devcool.domain.presence.port.in;

/**
 * Tracks a user's live connections and announces online/offline (P4-T10). Never throws: presence is
 * best-effort and must not break the socket it describes.
 */
public interface PresenceUseCase {

  /** A WebSocket opened. The user's first live connection announces online. */
  void connected(Long userId, String connectionId);

  /** A client PING: keeps the connection live; announces online if it had expired. */
  void heartbeat(Long userId, String connectionId);

  /** A WebSocket closed. */
  void disconnected(Long userId, String connectionId);
}
