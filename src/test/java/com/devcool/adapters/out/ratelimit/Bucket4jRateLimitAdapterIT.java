package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.support.AbstractIntegrationTest;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.lettuce.core.RedisClient;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** P4-T13 Done when #1: real token buckets in Valkey, shared by every adapter (= every task). */
class Bucket4jRateLimitAdapterIT extends AbstractIntegrationTest {

  /** Refill so slow that a burst count is exact however slow the machine is. */
  private static final RateLimitProperties.Limit BURST_20 =
      new RateLimitProperties.Limit(20, 20, Duration.ofHours(1));

  private static final RateLimitProperties.Limit ONE_PER_300_MS =
      new RateLimitProperties.Limit(1, 1, Duration.ofMillis(300));

  @Autowired LettuceConnectionFactory connectionFactory;
  @Autowired StringRedisTemplate redis;

  private String prefix;
  private RateLimitProperties properties;

  @BeforeEach
  void freshKeys() {
    // The container is reused across runs: never collide with an earlier run's buckets.
    prefix = "rl-it-" + UUID.randomUUID() + ":";
    properties =
        new RateLimitProperties(
            prefix,
            Duration.ofMillis(500),
            Duration.ofSeconds(5),
            Map.of(
                RateLimitPolicy.SEND, BURST_20,
                RateLimitPolicy.PING, ONE_PER_300_MS));
  }

  @Test
  void burstOf25_allows20_andRefusesTheRestWithAPositiveWait() {
    Bucket4jRateLimitAdapter adapter = adapter("node-a");

    List<Optional<Duration>> results = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      results.add(adapter.tryAcquire(RateLimitPolicy.SEND, "7"));
    }

    assertThat(results.subList(0, 20)).allMatch(Optional::isEmpty);
    assertThat(results.subList(20, 25))
        .allSatisfy(wait -> assertThat(wait).hasValueSatisfying(w -> assertThat(w).isPositive()));
  }

  /** Two tasks, one user: 10 + 10 spend the shared bucket, so the 21st is refused on either. */
  @Test
  void twoNodes_shareOneUserBucket() {
    Bucket4jRateLimitAdapter nodeA = adapter("node-a");
    Bucket4jRateLimitAdapter nodeB = adapter("node-b");

    for (int i = 0; i < 10; i++) {
      assertThat(nodeA.tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
      assertThat(nodeB.tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
    }

    assertThat(nodeA.tryAcquire(RateLimitPolicy.SEND, "7")).isPresent();
    assertThat(nodeB.tryAcquire(RateLimitPolicy.SEND, "7")).isPresent();
  }

  /** Tomcat ids repeat across nodes: connection "1" on node A and on node B are two budgets. */
  @Test
  void sameConnectionIdOnTwoNodes_hasTwoBudgets() {
    Bucket4jRateLimitAdapter nodeA = adapter("node-a");
    Bucket4jRateLimitAdapter nodeB = adapter("node-b");

    assertThat(nodeA.tryAcquire(RateLimitPolicy.PING, "1")).isEmpty();
    assertThat(nodeB.tryAcquire(RateLimitPolicy.PING, "1")).isEmpty();
    assertThat(nodeA.tryAcquire(RateLimitPolicy.PING, "1")).isPresent();
  }

  @Test
  void refusedAction_isAllowedAgainAfterTheRefill() {
    Bucket4jRateLimitAdapter adapter = adapter("node-a");
    assertThat(adapter.tryAcquire(RateLimitPolicy.PING, "conn-9")).isEmpty();
    assertThat(adapter.tryAcquire(RateLimitPolicy.PING, "conn-9")).isPresent();

    await()
        .atMost(Duration.ofSeconds(2))
        .until(() -> adapter.tryAcquire(RateLimitPolicy.PING, "conn-9").isEmpty());
  }

  /** Replaces forgetConnection: a closed connection's bucket expires on its own. */
  @Test
  void bucketKey_expiresOnItsOwn() {
    adapter("node-a").tryAcquire(RateLimitPolicy.PING, "conn-ttl");

    Long ttlMs =
        redis.getExpire(
            prefix + "PING:node-a:conn-ttl", java.util.concurrent.TimeUnit.MILLISECONDS);
    assertThat(ttlMs).isPositive();
  }

  private Bucket4jRateLimitAdapter adapter(String nodeId) {
    RedisClient client = (RedisClient) connectionFactory.getNativeClient();
    ProxyManager<String> proxyManager = Bucket4jProxyManagers.lettuce(client, properties);
    return new Bucket4jRateLimitAdapter(() -> proxyManager, properties, nodeId, Clock.systemUTC());
  }
}
