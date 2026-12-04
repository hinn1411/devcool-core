package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.presence.port.out.PresencePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * {@code presence:{u}:conns}: a ZSET of connId → expiry ms, scored with Valkey {@code TIME} so node
 * clocks don't matter. {@code presence:{u}:pending} holds the offline token of a running grace
 * timer. The {@code {u}} hash tag keeps a user's keys in one slot for the scripts.
 *
 * <p>{@code presence:due} (userId → earliest live expiry) is the P4-T11 sweeper's index. It lives
 * in another slot, so it's written after the script and only ever added to: while a user has live
 * conns, the earliest expiry only moves later, so a stale write can only make the sweeper look
 * early, never miss a user.
 */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisPresenceAdapter implements PresencePort {

  private static final String DUE_KEY = "presence:due";

  /** Garbage-collects a user's key if nothing touches or sweeps it any more. */
  private static final Duration RETENTION = Duration.ofHours(1);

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

  public RedisPresenceAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public boolean touchConnection(Long userId, String connectionId, Duration ttl) {
    return run(
        userId,
        TOUCH,
        connectionId,
        String.valueOf(ttl.toMillis()),
        String.valueOf(ttl.plus(RETENTION).toMillis()));
  }

  @Override
  public boolean removeConnection(Long userId, String connectionId, String offlineToken) {
    return run(userId, REMOVE, connectionId, offlineToken, String.valueOf(RETENTION.toMillis()));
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
  public Set<Long> findOnline(Collection<Long> userIds) {
    // One single-slot call per user: a multi-key script can't span cluster slots. At most 100
    // ids per pull (P4-T13 rate-limits it), each a sub-ms round trip in the same AZ.
    try {
      Set<Long> online = new HashSet<>();
      for (Long userId : userIds) {
        Long live = redis.execute(COUNT_LIVE, keys(userId).subList(0, 1));
        if (live != null && live > 0) {
          online.add(userId);
        }
      }
      return online;
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
  }

  /** Runs a script returning {transition flag, earliest live expiry or -1}; returns the flag. */
  @SuppressWarnings("rawtypes")
  private boolean run(Long userId, RedisScript<List> script, String... args) {
    try {
      List<?> result = redis.execute(script, keys(userId), (Object[]) args);
      long earliestExpiry = ((Number) result.get(1)).longValue();
      if (earliestExpiry >= 0) {
        redis.opsForZSet().add(DUE_KEY, String.valueOf(userId), earliestExpiry);
      }
      return ((Number) result.get(0)).longValue() == 1;
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Presence store unavailable", e);
    }
  }

  /** {conns, pending}: every presence script takes both, in this order. */
  private static List<String> keys(Long userId) {
    String tag = "presence:{" + userId + "}";
    return List.of(tag + ":conns", tag + ":pending");
  }
}
