package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

/** P4-T10 slice A: Done when #2 (adapter half) and #5 against real Valkey. */
class RedisPresenceAdapterIT extends AbstractIntegrationTest {

  private static final Duration TTL = Duration.ofSeconds(60);
  private static final int THREADS = 20;

  @Autowired PresencePort presence;
  @Autowired StringRedisTemplate redis;

  /** The shared container may be reused across runs: pick a user nobody else uses. */
  private final long userId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);

  private final String conns = "presence:{" + userId + "}:conns";

  @Test
  void firstTouchReportsOnlineOnlyOnce() throws Exception {
    List<Boolean> results = concurrently(i -> presence.touchConnection(userId, "c" + i, TTL));

    assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
    assertThat(redis.opsForZSet().zCard(conns)).isEqualTo(THREADS);
  }

  @Test
  void secondTouchOfLiveConnectionIsNotOnline() {
    assertThat(presence.touchConnection(userId, "a", TTL)).isTrue();

    assertThat(presence.touchConnection(userId, "a", TTL)).isFalse();
  }

  @Test
  void removingOneOfTwoKeepsUserOnline() {
    presence.touchConnection(userId, "a", TTL);
    presence.touchConnection(userId, "b", TTL);

    assertThat(presence.removeConnection(userId, "a")).isFalse();
    assertThat(presence.removeConnection(userId, "b")).isTrue();
  }

  @Test
  void removingAnUnknownConnectionIsNotATransition() {
    assertThat(presence.removeConnection(userId, "never-touched")).isFalse();
  }

  @Test
  void concurrentRemovesReportEmptyExactlyOnce() throws Exception {
    for (int i = 0; i < THREADS; i++) {
      presence.touchConnection(userId, "c" + i, TTL);
    }

    List<Boolean> results = concurrently(i -> presence.removeConnection(userId, "c" + i));

    assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
  }

  @Test
  void touchResetsScoreToNowPlusTtl() {
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add(conns, "a", valkeyNowMillis() + 5_000);

    presence.touchConnection(userId, "a", TTL);

    assertThat(redis.opsForZSet().score(conns, "a"))
        .isCloseTo(valkeyNowMillis() + TTL.toMillis(), within(2_000.0));
    assertThat(redis.getExpire(conns)).as("safety expiry on the user's key").isPositive();
  }

  @Test
  void expiredConnectionsDoNotCountAndArePruned() {
    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);

    assertThat(presence.touchConnection(userId, "a", TTL)).as("dead conn is not live").isTrue();
    assertThat(redis.opsForZSet().score(conns, "dead")).isNull();

    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);
    assertThat(presence.removeConnection(userId, "a")).as("only a dead conn left").isTrue();
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
  }

  @Test
  void updatesDueIndexWithEarliestExpiry() {
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add(conns, "a", valkeyNowMillis() + 30_000);
    presence.touchConnection(userId, "b", TTL);

    assertThat(due()).isEqualTo(redis.opsForZSet().score(conns, "a"));

    presence.removeConnection(userId, "a");
    assertThat(due()).isEqualTo(redis.opsForZSet().score(conns, "b"));

    presence.removeConnection(userId, "b");
    assertThat(due()).as("kept for the P4-T11 sweeper when the user goes empty").isNotNull();
  }

  private Double due() {
    return redis.opsForZSet().score("presence:due", String.valueOf(userId));
  }

  private long valkeyNowMillis() {
    return redis.execute((RedisCallback<Long>) c -> c.serverCommands().time());
  }

  /** Releases {@link #THREADS} calls together with one latch; returns each call's result. */
  private List<Boolean> concurrently(IntPredicate call) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        int n = i;
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.test(n);
                }));
      }
      start.countDown();
      List<Boolean> results = new ArrayList<>();
      for (Future<Boolean> f : futures) {
        results.add(f.get());
      }
      return results;
    }
  }
}
