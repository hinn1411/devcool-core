package com.devcool.domain.presence.model;

import java.time.Duration;

/** Live sockets per user, across all nodes. */
public final class ConnectionCap {

  public static final int MAX_LIVE = 10;

  /** A socket is live this long after its last PING (client pings every 25 s). */
  public static final Duration LIVE_TTL = Duration.ofSeconds(60);

  private ConnectionCap() {}
}
