package com.devcool.domain.common.port.out;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.Optional;

/** Token buckets shared by every task (P4-T13). */
public interface RateLimitPort {

  /**
   * Takes one token from {@code policy}'s bucket for {@code subject} and returns empty, or returns
   * the wait until one is available. Never throws: an unreachable store allows the action.
   */
  Optional<Duration> tryAcquire(RateLimitPolicy policy, String subject);

  /** Records one use and returns empty, or returns the wait until {@code action} is allowed. */
  @Deprecated
  Optional<Duration> tryAcquire(String connectionId, String action, Duration interval);

  /** The connection closed: drop its budgets. */
  @Deprecated
  void forgetConnection(String connectionId);
}
