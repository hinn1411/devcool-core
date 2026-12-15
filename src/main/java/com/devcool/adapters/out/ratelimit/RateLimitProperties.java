package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code devcool.rate-limits.*}: one token bucket per policy.
 *
 * @param requestTimeout a slower Valkey call allows the action
 * @param reconnectBackoff wait after a failed connect before trying again
 */
@ConfigurationProperties("devcool.rate-limits")
public record RateLimitProperties(
    String keyPrefix,
    Duration requestTimeout,
    Duration reconnectBackoff,
    Map<RateLimitPolicy, Limit> limits) {

  /** Fails startup on a missing policy: a typo must not silently disable a limit. */
  public RateLimitProperties {
    limits = limits == null ? Map.of() : Map.copyOf(limits);
    Map<RateLimitPolicy, Limit> configured = limits;
    List<RateLimitPolicy> missing =
        Arrays.stream(RateLimitPolicy.values()).filter(p -> !configured.containsKey(p)).toList();
    if (!missing.isEmpty()) {
      throw new IllegalArgumentException("devcool.rate-limits.limits missing " + missing);
    }
  }

  /** {@code capacity} tokens, plus {@code refillTokens} every {@code refillPeriod}. */
  public record Limit(long capacity, long refillTokens, Duration refillPeriod) {}
}
