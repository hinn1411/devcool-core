package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcool.domain.common.RateLimitPolicy;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RateLimitPropertiesTest {

  /** A typo in a limit's key must fail startup, not silently disable the limit. */
  @Test
  void missingPolicy_failsFast() {
    Map<RateLimitPolicy, RateLimitProperties.Limit> limits =
        new EnumMap<>(RateLimitPropertiesFixture.allPolicies(Map.of()));
    limits.remove(RateLimitPolicy.TICKET);

    assertThatThrownBy(
            () ->
                new RateLimitProperties(
                    "rl:", Duration.ofMillis(200), Duration.ofSeconds(5), limits))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("TICKET");
  }
}
