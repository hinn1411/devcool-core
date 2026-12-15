package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Dashed keys in application.properties bind to their policy. */
class RateLimitPropertiesIT extends AbstractIntegrationTest {

  @Autowired RateLimitProperties properties;

  @Test
  void everyPolicyIsConfigured() {
    assertThat(properties.limits()).containsOnlyKeys(RateLimitPolicy.values());
  }

  @Test
  void dashedKeysBindToTheirPolicy() {
    assertThat(properties.limits())
        .containsEntry(
            RateLimitPolicy.SEND, new RateLimitProperties.Limit(20, 10, Duration.ofSeconds(1)))
        .containsEntry(
            RateLimitPolicy.TYPING_CONNECTION,
            new RateLimitProperties.Limit(1, 1, Duration.ofSeconds(2)))
        .containsEntry(
            RateLimitPolicy.DIRECT_CHAT,
            new RateLimitProperties.Limit(20, 20, Duration.ofHours(1)));
  }

  @Test
  void testRunsUseTheirOwnKeyPrefix() {
    assertThat(properties.keyPrefix()).startsWith("rl-test-").endsWith(":");
  }
}
