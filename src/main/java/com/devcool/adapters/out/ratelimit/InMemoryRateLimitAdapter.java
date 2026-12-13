package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Node-local per-connection budgets: exact, because a connection never moves node (unlike per-user
 * limits, which would allow N× on N tasks; learning/10 §7). One use per interval, no burst.
 */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the shared Clock; not owned state")
public class InMemoryRateLimitAdapter implements RateLimitPort {

  private final Clock clock;

  /** connectionId → action → epoch ms from which the next use is allowed. */
  private final Map<String, Map<String, Long>> nextAllowedAtMs = new ConcurrentHashMap<>();

  public InMemoryRateLimitAdapter(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Optional<Duration> tryAcquire(RateLimitPolicy policy, String subject) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Duration> tryAcquire(String connectionId, String action, Duration interval) {
    long nowMs = clock.millis();
    // A box, because the compute lambda can't assign a local; 0 = allowed.
    long[] retryAfterMs = {0};
    Map<String, Long> actionsOfConnection =
        nextAllowedAtMs.computeIfAbsent(connectionId, id -> new ConcurrentHashMap<>());
    // compute is atomic per key: two racing frames can't both be allowed.
    actionsOfConnection.compute(
        action,
        (ignored, allowedAtMs) -> {
          boolean throttled = allowedAtMs != null && nowMs < allowedAtMs;
          if (throttled) {
            retryAfterMs[0] = allowedAtMs - nowMs;
            return allowedAtMs; // a throttled use doesn't extend the window
          }
          return nowMs + interval.toMillis();
        });
    return retryAfterMs[0] > 0 ? Optional.of(Duration.ofMillis(retryAfterMs[0])) : Optional.empty();
  }

  @Override
  public void forgetConnection(String connectionId) {
    nextAllowedAtMs.remove(connectionId);
  }
}
