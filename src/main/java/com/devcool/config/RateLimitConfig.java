package com.devcool.config;

import com.devcool.adapters.out.ratelimit.Bucket4jProxyManagers;
import com.devcool.adapters.out.ratelimit.Bucket4jRateLimitAdapter;
import com.devcool.adapters.out.ratelimit.RateLimitProperties;
import io.lettuce.core.RedisClient;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

/** Bucket4j on the app's own Lettuce client. */
@Configuration
public class RateLimitConfig {

  /** Standalone client: the Serverless endpoint routes for it (ADR-0006). */
  @Bean
  Bucket4jRateLimitAdapter rateLimitAdapter(
      LettuceConnectionFactory connectionFactory,
      RateLimitProperties properties,
      @Qualifier("backplaneNodeId") String backplaneNodeId,
      Clock clock) {
    return new Bucket4jRateLimitAdapter(
        () -> {
          // Null before the factory starts; a cluster client is a misconfiguration.
          if (!(connectionFactory.getNativeClient() instanceof RedisClient client)) {
            throw new IllegalStateException("Rate limiter needs a standalone RedisClient");
          }
          return Bucket4jProxyManagers.lettuce(client, properties);
        },
        properties,
        backplaneNodeId,
        clock);
  }
}
