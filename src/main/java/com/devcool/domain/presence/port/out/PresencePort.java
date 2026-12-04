package com.devcool.domain.presence.port.out;

import java.time.Duration;
import java.util.Collection;
import java.util.Set;

/** Per-user live connections shared by every node (03 §7). */
public interface PresencePort {

  /**
   * Adds the connection, or pushes its expiry to now + ttl, and cancels a pending offline. True
   * when the user had no live connection and no pending offline before this call.
   */
  boolean touchConnection(Long userId, String connectionId, Duration ttl);

  /**
   * Removes the connection. True when this call removed it and the user has no live one left; then
   * {@code offlineToken} becomes the user's pending offline, in the same atomic step.
   */
  boolean removeConnection(Long userId, String connectionId, String offlineToken);

  /**
   * Clears the pending offline if it still holds {@code offlineToken} and the user has no live
   * connection. True only then, so a stale timer (a reconnect and a later close happened since)
   * does nothing.
   */
  boolean confirmOffline(Long userId, String offlineToken);

  /** The subset of {@code userIds} with at least one live connection. Read-only. */
  Set<Long> findOnline(Collection<Long> userIds);
}
