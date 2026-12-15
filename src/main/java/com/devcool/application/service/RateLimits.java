package com.devcool.application.service;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;

/** Call before any membership check or DB work. */
public final class RateLimits {

  private RateLimits() {}

  /** Throws {@link RateLimitedException} with the wait when over budget. */
  public static void acquire(RateLimitPort port, RateLimitPolicy policy, String subject) {
    port.tryAcquire(policy, subject)
        .ifPresent(
            wait -> {
              throw new RateLimitedException(wait);
            });
  }

  public static void acquire(RateLimitPort port, RateLimitPolicy policy, Long userId) {
    acquire(port, policy, String.valueOf(userId));
  }
}
