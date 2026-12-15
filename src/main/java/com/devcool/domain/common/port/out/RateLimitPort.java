package com.devcool.domain.common.port.out;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.Optional;

/** Token buckets shared by every task. */
public interface RateLimitPort {

  /** Empty if a token was taken, else the wait. Never throws: store down = allowed. */
  Optional<Duration> tryAcquire(RateLimitPolicy policy, String subject);
}
