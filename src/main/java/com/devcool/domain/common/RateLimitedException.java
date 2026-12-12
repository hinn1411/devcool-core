package com.devcool.domain.common;

import java.time.Duration;
import java.util.Map;

/** Too many requests; retry after {@link #retryAfter()} (429, NACK RATE_LIMITED). */
public class RateLimitedException extends DomainException {

  private final Duration retryAfter;

  public RateLimitedException(Duration retryAfter) {
    super(ErrorCode.RATE_LIMITED, "Rate limited", Map.of());
    this.retryAfter = retryAfter;
  }

  public Duration retryAfter() {
    return retryAfter;
  }
}
