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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

/** P4-T10 slices A and C: Done when #2 (adapter half), #3/#4 (token fencing), #5 on real Valkey. */
class RedisPresenceAdapterIT extends AbstractIntegrationTest {

  private static final Duration TTL = Duration.ofSeconds(60);
  private static final int THREADS = 20;

  @Autowired PresencePort presence;
  @Autowired StringRedisTemplate redis;
  @Autowired ReactiveStringRedisTemplate reactiveRedis;

  @Autowired
  @Qualifier("backplaneNodeId")
  String nodeId;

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

    assertThat(presence.removeConnection(userId, "a", "t")).isFalse();
    assertThat(presence.removeConnection(userId, "b", "t")).isTrue();
  }

  @Test
  void removingAnUnknownConnectionIsNotATransition() {
    assertThat(presence.removeConnection(userId, "never-touched", "t")).isFalse();
  }

  @Test
  void concurrentRemovesReportEmptyExactlyOnce() throws Exception {
    for (int i = 0; i < THREADS; i++) {
      presence.touchConnection(userId, "c" + i, TTL);
    }

    List<Boolean> results = concurrently(i -> presence.removeConnection(userId, "c" + i, "t" + i));

    assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
  }

  @Test
  void touchResetsScoreToNowPlusTtl() {
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add(conns, member("a"), valkeyNowMillis() + 5_000);

    presence.touchConnection(userId, "a", TTL);

    assertThat(redis.opsForZSet().score(conns, member("a")))
        .isCloseTo(valkeyNowMillis() + TTL.toMillis(), within(2_000.0));
    assertThat(redis.getExpire(conns)).as("safety expiry on the user's key").isPositive();
  }

  @Test
  void expiredConnectionsDoNotCountAndArePruned() {
    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);

    assertThat(presence.touchConnection(userId, "a", TTL)).as("dead conn is not live").isTrue();
    assertThat(redis.opsForZSet().score(conns, "dead")).isNull();

    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);
    assertThat(presence.removeConnection(userId, "a", "t")).as("only a dead conn left").isTrue();
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
  }

  @Test
  void updatesDueIndexWithEarliestExpiry() {
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add(conns, member("a"), valkeyNowMillis() + 30_000);
    presence.touchConnection(userId, "b", TTL);

    assertThat(due()).isEqualTo(redis.opsForZSet().score(conns, member("a")));

    presence.removeConnection(userId, "a", "t");
    assertThat(due()).isEqualTo(redis.opsForZSet().score(conns, member("b")));

    presence.removeConnection(userId, "b", "t");
    assertThat(due()).as("kept for the P4-T11 sweeper when the user goes empty").isNotNull();
  }

  // ---- slice C: pending offline (#3, #4) ----

  @Test
  void lastCloseLeavesAPendingOfflineThatConfirmsOnce() {
    presence.touchConnection(userId, "a", TTL);
    assertThat(presence.removeConnection(userId, "a", "t1")).isTrue();

    assertThat(presence.confirmOffline(userId, "t1")).isTrue();
    assertThat(presence.confirmOffline(userId, "t1")).as("called twice -> one effect").isFalse();
  }

  @Test
  void reconnectWithinGraceIsNotOnlineAndCancelsThePendingOffline() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");

    assertThat(presence.touchConnection(userId, "b", TTL))
        .as("resume is not a new online")
        .isFalse();
    assertThat(presence.confirmOffline(userId, "t1")).isFalse();
  }

  @Test
  void staleTokenIsFencedAfterReconnectAndCloseOnAnotherNode() {
    presence.touchConnection(userId, "n1", TTL);
    assertThat(presence.removeConnection(userId, "n1", "t1")).isTrue();
    assertThat(presence.touchConnection(userId, "n2", TTL)).isFalse();
    assertThat(presence.removeConnection(userId, "n2", "t2")).isTrue();

    assertThat(presence.confirmOffline(userId, "t1")).as("n1's timer is stale").isFalse();
    assertThat(presence.confirmOffline(userId, "t2")).isTrue();
  }

  @Test
  void touchAfterConfirmedOfflineIsOnlineAgain() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");
    presence.confirmOffline(userId, "t1");

    assertThat(presence.touchConnection(userId, "b", TTL)).isTrue();
  }

  @Test
  void closingOneOfTwoLeavesNoPendingOffline() {
    presence.touchConnection(userId, "a", TTL);
    presence.touchConnection(userId, "b", TTL);
    presence.removeConnection(userId, "a", "t1");

    assertThat(presence.confirmOffline(userId, "t1")).isFalse();
  }

  @Test
  void pendingOfflineHasASafetyExpiry() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");

    assertThat(redis.getExpire("presence:{" + userId + "}:pending")).isPositive();
  }

  // ---- review fixes ----

  @Test
  void sameConnectionIdOnTwoNodesCountsAsTwoConnections() {
    PresencePort otherNode = new RedisPresenceAdapter(redis, reactiveRedis, "other-node");

    assertThat(presence.touchConnection(userId, "1", TTL)).isTrue();
    assertThat(otherNode.touchConnection(userId, "1", TTL)).isFalse();

    assertThat(presence.removeConnection(userId, "1", "t")).as("other node still live").isFalse();
  }

  @Test
  void lateTouchAfterCloseDoesNotReviveTheConnection() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");

    assertThat(presence.touchConnection(userId, "a", TTL)).isFalse();
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
    assertThat(presence.confirmOffline(userId, "t1")).as("offline still confirms").isTrue();
  }

  // ---- slice D: pull (#6) ----

  @Test
  void findOnlineKeepsOnlyUsersWithALiveConnection() {
    long expired = userId + 1;
    long never = userId + 2;
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add("presence:{" + expired + "}:conns", "x", valkeyNowMillis() - 1_000);

    assertThat(presence.findOnline(List.of(userId, expired, never))).containsExactly(userId);
    assertThat(redis.opsForZSet().zCard("presence:{" + expired + "}:conns"))
        .as("a read never prunes")
        .isEqualTo(1);
  }

  private String member(String connectionId) {
    return nodeId + ":" + connectionId;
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
