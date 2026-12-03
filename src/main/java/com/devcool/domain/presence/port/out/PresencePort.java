package com.devcool.domain.presence.port.out;

import java.time.Duration;

/**
 * Live WebSocket connections per user, shared by every node (03 §7, P4-T10). A connection is live
 * until its expiry; expired ones don't count. Each call is atomic per user across nodes.
 */
public interface PresencePort {

  /**
   * Adds the connection, or pushes its expiry to now + {@code ttl}. True when the user had no live
   * connection before this call (the offline → online transition).
   */
  boolean touchConnection(Long userId, String connectionId, Duration ttl);

  /** Removes the connection. True when this call removed it and the user has no live one left. */
  boolean removeConnection(Long userId, String connectionId);
}
