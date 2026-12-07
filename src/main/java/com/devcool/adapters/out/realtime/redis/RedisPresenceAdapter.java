package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.model.SweepResult;
import com.devcool.domain.presence.port.out.PresencePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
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
 * Keys per user share one slot ({@code {u}}): {@code conns}, {@code pending}, {@code closed}.
 * {@code presence:due} is the P4-T11 sweep index, in another slot: written after the script.
 */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisPresenceAdapter implements PresencePort {

  private static final Logger log = LoggerFactory.getLogger(RedisPresenceAdapter.class);

  private static final String DUE_KEY = "presence:due";
  private static final Duration RETENTION = Duration.ofHours(1);
  private static final Duration CLOSED_MEMORY = Duration.ofMinutes(2);
  private static final Duration PULL_TIMEOUT = Duration.ofSeconds(2);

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
    throw new UnsupportedOperationException();
  }

  @Override
  public SweepResult sweep(DueUser user, Duration staleAfter) {
    throw new UnsupportedOperationException();
  }

  /** Runs a script returning {transition flag, earliest expiry or -1}; returns the flag. */
  @SuppressWarnings("rawtypes")
  private boolean run(Long userId, RedisScript<List> script, String... args) {
    List<?> result;
    try {
      result = redis.execute(script, keys(userId), (Object[]) args);
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
    if (result == null) { // only inside a pipeline/transaction, which presence never opens
      throw new ServiceUnavailableException("Presence script returned no result", null);
    }
    long earliestExpiry = ((Number) result.get(1)).longValue();
    if (earliestExpiry >= 0) {
      indexDue(userId, earliestExpiry);
    }
    return ((Number) result.get(0)).longValue() == 1;
  }

  /** Best effort: the transition is already applied; a miss only delays the sweep. */
  private void indexDue(Long userId, long earliestExpiry) {
    try {
      redis.opsForZSet().add(DUE_KEY, String.valueOf(userId), earliestExpiry);
    } catch (DataAccessException e) {
      log.warn("presence:due not updated for user {}", userId, e);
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
