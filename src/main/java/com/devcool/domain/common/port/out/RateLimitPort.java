package com.devcool.domain.common.port.out;

import java.time.Duration;
import java.util.Optional;

/** Per-connection limits: a connection lives on one node, so node-local state is exact. */
public interface RateLimitPort {

  /** Records one use and returns empty, or returns the wait until {@code action} is allowed. */
  Optional<Duration> tryAcquire(String connectionId, String action, Duration interval);

  /** The connection closed: drop its budgets. */
  void forgetConnection(String connectionId);
}
