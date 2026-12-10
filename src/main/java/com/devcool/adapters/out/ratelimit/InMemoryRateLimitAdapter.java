package com.devcool.adapters.out.ratelimit;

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

  /** connectionId → action → epoch ms of the next allowed use. */
  private final Map<String, Map<String, Long>> nextAllowed = new ConcurrentHashMap<>();

  public InMemoryRateLimitAdapter(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Optional<Duration> tryAcquire(String connectionId, String action, Duration interval) {
    long now = clock.millis();
    long[] wait = {0};
    nextAllowed
        .computeIfAbsent(connectionId, id -> new ConcurrentHashMap<>())
        .compute(
            action,
            (a, next) -> {
              if (next != null && now < next) {
                wait[0] = next - now;
                return next; // a throttled use doesn't extend the window
              }
              return now + interval.toMillis();
            });
    return wait[0] > 0 ? Optional.of(Duration.ofMillis(wait[0])) : Optional.empty();
  }

  @Override
  public void forgetConnection(String connectionId) {
    nextAllowed.remove(connectionId);
  }
}
