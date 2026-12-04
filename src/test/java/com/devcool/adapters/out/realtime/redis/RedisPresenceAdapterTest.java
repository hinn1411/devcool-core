package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.devcool.domain.common.ServiceUnavailableException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisPresenceAdapterTest {

  /** Every call on the template fails like a Valkey outage. */
  private final StringRedisTemplate down =
      mock(
          StringRedisTemplate.class,
          invocation -> {
            throw new RedisConnectionFailureException("down");
          });

  private final RedisPresenceAdapter adapter = new RedisPresenceAdapter(down);

  @Test
  void touchMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.touchConnection(7L, "c", Duration.ofSeconds(60)))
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
  void confirmOfflineMapsAnOutageToServiceUnavailable() {
    assertThatThrownBy(() -> adapter.confirmOffline(7L, "t"))
        .isInstanceOf(ServiceUnavailableException.class);
  }
}
