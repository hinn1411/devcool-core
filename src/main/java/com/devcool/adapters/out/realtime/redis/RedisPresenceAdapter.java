package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import com.devcool.domain.presence.port.out.PresencePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * Per-user keys share one slot ({@code {u}}). {@code presence:due}, the sweep index, is in another
 * slot, so it is written after each script.
 */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisPresenceAdapter implements PresencePort {

  private static final Logger log = LoggerFactory.getLogger(RedisPresenceAdapter.class);

  private static final String DUE_KEY = "presence:due";
  private static final Duration RETENTION = Duration.ofHours(1);
  private static final Duration CLOSED_MEMORY = Duration.ofMinutes(2);
  private static final Duration PULL_TIMEOUT = Duration.ofSeconds(2);

  /** Mirror presence-sweep.lua. */
  private static final long SWEEP_EXPIRED = 1;

  private static final long SWEEP_ABANDONED_GRACE = 2;

  private static final long DROP_FROM_INDEX = -1;

  @SuppressWarnings("rawtypes")
  private static final RedisScript<List> TOUCH =
      RedisScript.of(new ClassPathResource("redis/presence-touch.lua"), List.class);

  @SuppressWarnings("rawtypes")
  private static final RedisScript<List> REMOVE =
      RedisScript.of(new ClassPathResource("redis/presence-remove.lua"), List.class);

  private static final RedisScript<Long> CONFIRM_OFFLINE =
      RedisScript.of(new ClassPathResource("redis/presence-confirm-offline.lua"), Long.class);

  private static final RedisScript<Long> COUNT_LIVE =
      RedisScript.of(new ClassPathResource("redis/presence-count-live.lua"), Long.class);

  @SuppressWarnings("rawtypes")
  private static final RedisScript<List> FIND_DUE =
      RedisScript.of(new ClassPathResource("redis/presence-find-due.lua"), List.class);

  @SuppressWarnings("rawtypes")
  private static final RedisScript<List> SWEEP =
      RedisScript.of(new ClassPathResource("redis/presence-sweep.lua"), List.class);

  private static final RedisScript<Long> RELEASE_DUE =
      RedisScript.of(new ClassPathResource("redis/presence-due-release.lua"), Long.class);

  private final StringRedisTemplate redis;
  private final ReactiveStringRedisTemplate reactiveRedis;

  /** Tomcat connection ids are unique per node only. */
  private final String nodeId;

  public RedisPresenceAdapter(
      StringRedisTemplate redis,
      ReactiveStringRedisTemplate reactiveRedis,
      @Qualifier("backplaneNodeId") String nodeId) {
    this.redis = redis;
    this.reactiveRedis = reactiveRedis;
    this.nodeId = nodeId;
  }

  @Override
  public boolean touchConnection(Long userId, String connectionId, Duration ttl) {
    return run(userId, TOUCH, member(connectionId), millis(ttl), millis(ttl.plus(RETENTION)));
  }

  @Override
  public ConnectOutcome addConnection(Long userId, String connectionId, Duration ttl, int maxLive) {
    long status =
        runStatus(
            userId,
            TOUCH,
            member(connectionId),
            millis(ttl),
            millis(ttl.plus(RETENTION)),
            String.valueOf(maxLive));
    return switch ((int) status) {
      case 1 -> ConnectOutcome.ONLINE;
      case 2 -> ConnectOutcome.REFUSED;
      default -> ConnectOutcome.LIVE;
    };
  }

  @Override
  public boolean removeConnection(Long userId, String connectionId, String offlineToken) {
    return run(
        userId,
        REMOVE,
        member(connectionId),
        offlineToken,
        millis(RETENTION),
        millis(CLOSED_MEMORY));
  }

  @Override
  public boolean confirmOffline(Long userId, String offlineToken) {
    try {
      return Long.valueOf(1).equals(redis.execute(CONFIRM_OFFLINE, keys(userId), offlineToken));
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
  }

  @Override
  public long countLive(Long userId) {
    try {
      Long live = redis.execute(COUNT_LIVE, List.of(connsKey(userId)));
      return live == null ? 0 : live;
    } catch (RuntimeException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
  }

  /** Concurrent single-key calls; Lettuce pipelines them across cluster slots. */
  @Override
  public Set<Long> findOnline(Collection<Long> userIds) {
    try {
      Set<Long> online =
          Flux.fromIterable(userIds)
              .flatMap(
                  id ->
                      reactiveRedis
                          .execute(COUNT_LIVE, List.of(connsKey(id)))
                          .next()
                          .filter(live -> live > 0)
                          .map(live -> id))
              .collect(Collectors.toSet())
              .block(PULL_TIMEOUT);
      return online == null ? Set.of() : online;
    } catch (RuntimeException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
  }

  @Override
  public List<DueUser> findDue(int limit) {
    List<?> rows;
    try {
      rows = redis.execute(FIND_DUE, List.of(DUE_KEY), String.valueOf(limit));
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
    if (rows == null) {
      throw new ServiceUnavailableException("Presence due lookup returned no result", null);
    }
    return rows.stream()
        .map(row -> (List<?>) row)
        .map(
            row ->
                new DueUser(Long.valueOf((String) row.get(0)), ((Number) row.get(1)).longValue()))
        .toList();
  }

  /** The script decides; the index follows. */
  @Override
  public SweepResult sweep(DueUser user, Duration staleAfter) {
    Long userId = user.userId();
    List<?> result;
    try {
      result =
          redis.execute(
              SWEEP,
              List.of(connsKey(userId), pendingKey(userId)),
              millis(staleAfter),
              millis(RETENTION));
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
    if (result == null || result.isEmpty()) {
      throw new ServiceUnavailableException("Presence sweep returned no result", null);
    }
    long kind = ((Number) result.get(0)).longValue();
    long at = ((Number) result.get(1)).longValue();
    long nextDue = ((Number) result.get(2)).longValue();
    if (nextDue == DROP_FROM_INDEX) {
      releaseDue(user);
    } else { // may overwrite a concurrent touch: costs one early visit, or ≤ staleAfter late
      indexDue(userId, nextDue);
    }
    if (kind == SWEEP_EXPIRED) {
      return SweepResult.expired(Instant.ofEpochMilli(at));
    }
    if (kind == SWEEP_ABANDONED_GRACE) {
      return SweepResult.abandonedGrace(Instant.ofEpochMilli(at));
    }
    return SweepResult.none();
  }

  /** Runs a script returning {transition flag, earliest expiry or -1}; returns the flag. */
  @SuppressWarnings("rawtypes")
  private boolean run(Long userId, RedisScript<List> script, String... args) {
    return runStatus(userId, script, args) == 1;
  }

  /** The script's status, after indexing its earliest expiry for the sweeper. */
  private long runStatus(Long userId, RedisScript<List> script, String... args) {
    List<?> result;
    try {
      result = redis.execute(script, keys(userId), (Object[]) args);
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
    if (result == null || result.isEmpty()) { // null inside a pipeline/transaction
      throw new ServiceUnavailableException("Presence script returned no result", null);
    }
    long earliestExpiry = ((Number) result.get(1)).longValue();
    if (earliestExpiry >= 0) {
      indexDue(userId, earliestExpiry);
    }
    return ((Number) result.get(0)).longValue();
  }

  /** Best effort: the transition is already applied; a miss only delays the sweep. */
  private void indexDue(Long userId, long earliestExpiry) {
    try {
      redis.opsForZSet().add(DUE_KEY, String.valueOf(userId), earliestExpiry);
    } catch (DataAccessException e) {
      log.warn("presence:due not updated for user {}", userId, e);
    }
  }

  /** Best effort: a miss only means one more visit. */
  private void releaseDue(DueUser user) {
    try {
      redis.execute(
          RELEASE_DUE,
          List.of(DUE_KEY),
          String.valueOf(user.userId()),
          String.valueOf(user.dueAtMillis()));
    } catch (DataAccessException e) {
      log.warn("presence:due not released for user {}", user.userId(), e);
    }
  }

  private String member(String connectionId) {
    return nodeId + ":" + connectionId;
  }

  /** Every write script takes all three, in this order. */
  private static List<String> keys(Long userId) {
    return List.of(connsKey(userId), pendingKey(userId), closedKey(userId));
  }

  private static String connsKey(Long userId) {
    return "presence:{" + userId + "}:conns";
  }

  private static String pendingKey(Long userId) {
    return "presence:{" + userId + "}:pending";
  }

  private static String closedKey(Long userId) {
    return "presence:{" + userId + "}:closed";
  }

  private static String millis(Duration duration) {
    return String.valueOf(duration.toMillis());
  }
}
