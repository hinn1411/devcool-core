package com.devcool.domain.presence.port.out;

import java.time.Duration;
import java.util.Collection;
import java.util.Set;

/** Per-user live connections shared by every node (03 §7). */
public interface PresencePort {

  /**
   * Adds or refreshes the connection, cancelling a pending offline. True if the user became online.
   */
  boolean touchConnection(Long userId, String connectionId, Duration ttl);

  /** True if this removed the last live connection; {@code offlineToken} then becomes pending. */
  boolean removeConnection(Long userId, String connectionId, String offlineToken);

  /**
   * Compare-and-delete: true if {@code offlineToken} is still pending and no connection is live.
   */
  boolean confirmOffline(Long userId, String offlineToken);

  /** Users with a live connection. Read-only. */
  Set<Long> findOnline(Collection<Long> userIds);
}
