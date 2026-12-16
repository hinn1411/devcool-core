package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import com.devcool.domain.presence.model.SweepResult.Outcome;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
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

/**
 * P4-T10 slices A and C: Done when #2 (adapter half), #3/#4 (token fencing), #5 on real Valkey.
 * P4-T11: Done when #1–#3, #5, #6 (sweep script and due index).
 */
class RedisPresenceAdapterIT extends AbstractIntegrationTest {

  private static final Duration TTL = Duration.ofSeconds(60);
  private static final int THREADS = 20;
  private static final Duration STALE_AFTER = Duration.ofSeconds(30);
  private static final int CAP = 10;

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

  // ---- P4-T13b #4: the per-user cap is one atomic step ----

  @Test
  void addConnection_concurrentNewConnections_neverExceedTheCap() throws Exception {
    List<ConnectOutcome> outcomes = new ArrayList<>();
    List<Boolean> accepted =
        concurrently(
            i -> {
              ConnectOutcome outcome = presence.addConnection(userId, "c" + i, TTL, CAP);
              synchronized (outcomes) {
                outcomes.add(outcome);
              }
              return outcome != ConnectOutcome.REFUSED;
            });

    assertThat(accepted).filteredOn(Boolean::booleanValue).hasSize(CAP);
    assertThat(outcomes).filteredOn(ConnectOutcome.ONLINE::equals).hasSize(1);
    assertThat(redis.opsForZSet().zCard(conns)).isEqualTo(CAP);
  }

  @Test
  void addConnection_knownConnectionAtTheCap_isRefreshedNotRefused() {
    for (int i = 0; i < CAP; i++) {
      presence.addConnection(userId, "c" + i, TTL, CAP);
    }

    assertThat(presence.addConnection(userId, "c0", TTL, CAP)).isEqualTo(ConnectOutcome.LIVE);
    assertThat(presence.addConnection(userId, "c-new", TTL, CAP)).isEqualTo(ConnectOutcome.REFUSED);
  }

  @Test
  void addConnection_expiredConnections_doNotCount() {
    for (int i = 0; i < CAP; i++) {
      redis.opsForZSet().add(conns, member("dead" + i), valkeyNowMillis() - 1_000);
    }

    assertThat(presence.addConnection(userId, "c-new", TTL, CAP)).isEqualTo(ConnectOutcome.ONLINE);
  }

  /** Counts live connections on every node, not expired ones. */
  @Test
  void countLive_countsLiveConnectionsOnly() {
    presence.touchConnection(userId, "a", TTL);
    presence.touchConnection(userId, "b", TTL);
    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);

    assertThat(presence.countLive(userId)).isEqualTo(2L);
    assertThat(presence.countLive(userId + 1)).isZero();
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

  // ---- P4-T11 sweeper ----

  @Test
  void lastCloseIndexesTheUserAtCloseTime() {
    presence.touchConnection(userId, "a", TTL);

    presence.removeConnection(userId, "a", "t1");

    assertThat(due()).as("the sweeper looks at once").isCloseTo(valkeyNowMillis(), within(2_000.0));
  }

  @Test
  void findDueReturnsUsersWhoseCheckTimeHasPassedOnly() {
    long later = userId + 1;
    redis.opsForZSet().add("presence:due", String.valueOf(userId), 1);
    redis.opsForZSet().add("presence:due", String.valueOf(later), valkeyNowMillis() + 60_000);

    List<DueUser> found = presence.findDue(100);

    assertThat(found)
        .contains(new DueUser(userId, 1))
        .extracting(DueUser::userId)
        .doesNotContain(later);
  }

  @Test
  void sweepOfAllExpiredConnectionsReportsExpiredAtTheLastExpiry() {
    long now = valkeyNowMillis();
    redis.opsForZSet().add(conns, member("a"), now - 5_000);
    redis.opsForZSet().add(conns, member("b"), now - 2_000);
    DueUser dueUser = indexDue(now - 5_000);

    SweepResult result = presence.sweep(dueUser, STALE_AFTER);

    assertThat(result).isEqualTo(SweepResult.expired(Instant.ofEpochMilli(now - 2_000)));
    assertThat(redis.opsForZSet().zCard(conns)).isZero();
    assertThat(due()).as("removed from the index").isNull();
    assertThat(presence.sweep(dueUser, STALE_AFTER).outcome())
        .as("called twice -> one effect")
        .isEqualTo(Outcome.NONE);
  }

  @Test
  void concurrentSweepsReportExpiredExactlyOnce() throws Exception {
    long now = valkeyNowMillis();
    redis.opsForZSet().add(conns, member("a"), now - 1_000);
    DueUser dueUser = indexDue(now - 1_000);

    List<Boolean> results =
        concurrently(i -> presence.sweep(dueUser, STALE_AFTER).outcome() == Outcome.EXPIRED);

    assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
  }

  @Test
  void sweepWithALiveConnectionReindexesAtTheLiveExpiry() {
    presence.touchConnection(userId, "a", TTL);
    redis.opsForZSet().add(conns, "dead", valkeyNowMillis() - 1_000);
    DueUser dueUser = indexDue(valkeyNowMillis() - 1_000);

    assertThat(presence.sweep(dueUser, STALE_AFTER).outcome()).isEqualTo(Outcome.NONE);

    assertThat(redis.opsForZSet().score(conns, "dead")).isNull();
    assertThat(due()).isEqualTo(redis.opsForZSet().score(conns, member("a")));
  }

  @Test
  void sweepConfirmsAnAbandonedGraceAtTheCloseTime() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");
    long closedAt = valkeyNowMillis();

    SweepResult result = presence.sweep(new DueUser(userId, due().longValue()), Duration.ZERO);

    assertThat(result.outcome()).isEqualTo(Outcome.ABANDONED_GRACE);
    assertThat(result.at().toEpochMilli()).isCloseTo(closedAt, within(2_000L));
    assertThat(presence.confirmOffline(userId, "t1")).as("the pending is spent").isFalse();
    assertThat(presence.touchConnection(userId, "b", TTL)).as("next connect is online").isTrue();
  }

  @Test
  void sweepLeavesAFreshGraceAndRechecksWhenItGoesStale() {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");

    SweepResult result = presence.sweep(new DueUser(userId, due().longValue()), STALE_AFTER);

    assertThat(result.outcome()).isEqualTo(Outcome.NONE);
    assertThat(due()).isCloseTo(valkeyNowMillis() + STALE_AFTER.toMillis(), within(2_000.0));
    assertThat(presence.confirmOffline(userId, "t1")).as("the node's timer still wins").isTrue();
  }

  @Test
  void sweepOfAUserWithNothingLeftRemovesThemFromTheIndex() {
    DueUser dueUser = indexDue(valkeyNowMillis() - 1_000);

    assertThat(presence.sweep(dueUser, STALE_AFTER).outcome()).isEqualTo(Outcome.NONE);

    assertThat(due()).isNull();
  }

  @Test
  void timerAndSweepRacingOnOneTokenConfirmOfflineExactlyOnce() throws Exception {
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");
    DueUser dueUser = new DueUser(userId, due().longValue());

    List<Boolean> results =
        concurrently(
            i ->
                i % 2 == 0
                    ? presence.confirmOffline(userId, "t1")
                    : presence.sweep(dueUser, Duration.ZERO).outcome() == Outcome.ABANDONED_GRACE);

    assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
  }

  @Test
  void sweepKeepsAUserReindexedSinceItWasFound() {
    DueUser foundEarlier = new DueUser(userId, valkeyNowMillis() - 10_000);
    presence.touchConnection(userId, "a", TTL);
    presence.removeConnection(userId, "a", "t1");
    presence.confirmOffline(userId, "t1");
    Double reindexed = due();

    assertThat(presence.sweep(foundEarlier, STALE_AFTER).outcome()).isEqualTo(Outcome.NONE);

    assertThat(due()).as("a newer score is not removed").isEqualTo(reindexed);
  }

  @Test
  void sweepAgesALegacyPendingByItsTtl() {
    String pending = "presence:{" + userId + "}:pending";
    redis.opsForValue().set(pending, "t-old", Duration.ofHours(1).minusSeconds(40));
    DueUser dueUser = indexDue(valkeyNowMillis());

    SweepResult result = presence.sweep(dueUser, STALE_AFTER);

    assertThat(result.outcome()).isEqualTo(Outcome.ABANDONED_GRACE);
    assertThat(result.at().toEpochMilli()).isCloseTo(valkeyNowMillis() - 40_000, within(2_000L));
  }

  private DueUser indexDue(long dueAtMillis) {
    redis.opsForZSet().add("presence:due", String.valueOf(userId), dueAtMillis);
    return new DueUser(userId, dueAtMillis);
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
