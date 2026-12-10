package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.port.out.RateLimitPort;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Node-local per-connection budgets; exact because a connection never moves node. */
@Component
public class InMemoryRateLimitAdapter implements RateLimitPort {

  private final Clock clock;

  public InMemoryRateLimitAdapter(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Optional<Duration> tryAcquire(String connectionId, String action, Duration interval) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void forgetConnection(String connectionId) {
    throw new UnsupportedOperationException();
  }
}
