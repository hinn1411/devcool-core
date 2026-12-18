package com.devcool.domain.presence.model;

/** Result of adding a connection under the per-user cap. */
public enum ConnectOutcome {
  /** The user's first live connection. */
  ONLINE,
  /** Another live connection, or this one already was. */
  LIVE,
  /** At the cap; nothing was added. */
  REFUSED
}
