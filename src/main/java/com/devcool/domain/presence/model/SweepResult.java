package com.devcool.domain.presence.model;

import java.time.Instant;

/** {@code at}: last expiry (EXPIRED), close time (ABANDONED_GRACE), null (NONE). */
public record SweepResult(Outcome outcome, Instant at) {

  public enum Outcome {
    /** Live, grace still running, or already offline. */
    NONE,
    /** The node died while the user was online. */
    EXPIRED,
    /** The node died during the offline grace. */
    ABANDONED_GRACE
  }

  public static SweepResult none() {
    return new SweepResult(Outcome.NONE, null);
  }

  public static SweepResult expired(Instant lastExpiry) {
    return new SweepResult(Outcome.EXPIRED, lastExpiry);
  }

  public static SweepResult abandonedGrace(Instant closedAt) {
    return new SweepResult(Outcome.ABANDONED_GRACE, closedAt);
  }
}
