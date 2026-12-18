package com.devcool.domain.presence.port.in;

/** Online/offline from connection events. Never throws: presence must not break the socket. */
public interface PresenceUseCase {

  /** First live connection announces online. False: over the per-user cap, nothing tracked. */
  boolean connected(Long userId, String connectionId);

  /** Refreshes the connection. False: it had expired and the cap is now full. */
  boolean heartbeat(Long userId, String connectionId);

  void disconnected(Long userId, String connectionId);
}
