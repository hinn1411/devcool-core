package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.presence.model.ConnectOutcome;
import com.devcool.domain.presence.model.DueUser;
import com.devcool.domain.presence.port.out.PresencePort;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;

class RedisPresenceAdapterTest {

  private static final Duration TTL = Duration.ofSeconds(60);

  /** Every call fails like a Valkey outage. */
  private final StringRedisTemplate down = mock(StringRedisTemplate.class, inv -> outage());

  private final ReactiveStringRedisTemplate reactiveDown =
      mock(ReactiveStringRedisTemplate.class, inv -> outage());

  private final RedisPresenceAdapter adapter =
      new RedisPresenceAdapter(down, reactiveDown, "node-1");

  @Test
  void touchMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> touch(adapter, 7L, "c", TTL))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void removeMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.removeConnection(7L, "c", "t"))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void findOnlineMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.findOnline(List.of(7L)))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void findDueMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.findDue(100)).isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void sweepMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.sweep(new DueUser(7L, 1L), Duration.ofSeconds(30)))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void confirmOfflineMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.confirmOffline(7L, "t"))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  /**
   * Review #1: the script already applied the transition, so a lost index write must not hide it.
   */
  @Test
  @SuppressWarnings("unchecked")
  void dueIndexFailureKeepsTheTransition() {
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    ZSetOperations<String, String> zset = mock(ZSetOperations.class);
    doReturn(List.of(1L, 123L))
        .when(redis)
        .execute(any(RedisScript.class), anyList(), any(Object[].class));
    when(redis.opsForZSet()).thenReturn(zset);
    when(zset.add(anyString(), anyString(), anyDouble()))
        .thenThrow(new RedisConnectionFailureException("down"));

    RedisPresenceAdapter partial = new RedisPresenceAdapter(redis, reactiveDown, "node-1");

    assertThat(touch(partial, 7L, "c", TTL)).isTrue();
  }

  private static Object outage() {
    throw new RedisConnectionFailureException("down");
  }

  /** Uncapped add; true if the user became online. */
  private static boolean touch(PresencePort port, Long userId, String connId, Duration ttl) {
    return port.addConnection(userId, connId, ttl, Integer.MAX_VALUE) == ConnectOutcome.ONLINE;
  }
}
