package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/** Every policy gets a loose default; tests override the ones they exercise. */
final class RateLimitPropertiesFixture {

  private static final RateLimitProperties.Limit LOOSE =
      new RateLimitProperties.Limit(1000, 1000, Duration.ofSeconds(1));

  private RateLimitPropertiesFixture() {}

  static Map<RateLimitPolicy, RateLimitProperties.Limit> allPolicies(
      Map<RateLimitPolicy, RateLimitProperties.Limit> overrides) {
    Map<RateLimitPolicy, RateLimitProperties.Limit> limits = new EnumMap<>(RateLimitPolicy.class);
    for (RateLimitPolicy policy : RateLimitPolicy.values()) {
      limits.put(policy, LOOSE);
    }
    limits.putAll(overrides);
    return limits;
  }
}
