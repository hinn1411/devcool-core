package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code devcool.rate-limits.*} (P4-T13): one token bucket per policy.
 *
 * @param keyPrefix every bucket key starts with it ({@code rl:}); ITs use a fresh one per run
 * @param requestTimeout a slower Valkey call allows the action (fail open, D2)
 * @param reconnectBackoff after a failed connect, no new attempt before it; actions are allowed
 */
@ConfigurationProperties("devcool.rate-limits")
public record RateLimitProperties(
    String keyPrefix,
    Duration requestTimeout,
    Duration reconnectBackoff,
    Map<RateLimitPolicy, Limit> limits) {

  public RateLimitProperties {
    limits = limits == null ? Map.of() : Map.copyOf(limits);
  }

  /** {@code capacity} tokens, {@code refillTokens} more every {@code refillPeriod}, greedily. */
  public record Limit(long capacity, long refillTokens, Duration refillPeriod) {}
}
