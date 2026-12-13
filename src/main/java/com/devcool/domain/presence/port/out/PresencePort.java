package com.devcool.domain.presence.port.out;

import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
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

  /** The user's live connections, on every node. Read-only. */
  long countLive(Long userId);

  /** Users with a live connection. Read-only. */
  Set<Long> findOnline(Collection<Long> userIds);

  /** Up to {@code limit} due users, oldest first. */
  List<DueUser> findDue(int limit);

  /** Atomic check of a due user; a grace older than {@code staleAfter} is abandoned. */
  SweepResult sweep(DueUser user, Duration staleAfter);
}
