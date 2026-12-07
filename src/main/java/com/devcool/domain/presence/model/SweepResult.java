package com.devcool.domain.presence.model;

import java.time.Instant;

/**
 * What one sweep of a due user found. {@code at}: the last expiry for {@link Outcome#EXPIRED}, the
 * close time for {@link Outcome#ABANDONED_GRACE}, null for {@link Outcome#NONE}.
 */
public record SweepResult(Outcome outcome, Instant at) {

  public enum Outcome {
    /** Still live, a grace still running, or already offline. */
    NONE,
    /** Every connection expired without a close: the node died while the user was online. */
    EXPIRED,
    /** The last close's grace timer never confirmed: the node died during the grace. */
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
