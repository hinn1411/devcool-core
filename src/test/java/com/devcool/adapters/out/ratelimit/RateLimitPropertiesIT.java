package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** P4-T13 D3: every policy has a budget in application.properties; a missing one would allow. */
class RateLimitPropertiesIT extends AbstractIntegrationTest {

  @Autowired RateLimitProperties properties;

  @Test
  void everyPolicyIsConfigured() {
    assertThat(properties.limits()).containsOnlyKeys(RateLimitPolicy.values());
  }

  @Test
  void dashedKeysBindToTheirPolicy() {
    assertThat(properties.limits().get(RateLimitPolicy.SEND))
        .isEqualTo(new RateLimitProperties.Limit(20, 10, Duration.ofSeconds(1)));
    assertThat(properties.limits().get(RateLimitPolicy.TYPING_CONNECTION))
        .isEqualTo(new RateLimitProperties.Limit(1, 1, Duration.ofSeconds(2)));
    assertThat(properties.limits().get(RateLimitPolicy.DIRECT_CHAT))
        .isEqualTo(new RateLimitProperties.Limit(20, 20, Duration.ofHours(1)));
  }

  @Test
  void testRunsUseTheirOwnKeyPrefix() {
    assertThat(properties.keyPrefix()).startsWith("rl-test-").endsWith(":");
  }
}
