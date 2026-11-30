package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.devcool.domain.common.ServiceUnavailableException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class ValkeyTicketAdapterTest {

  @Mock StringRedisTemplate redis;
  @Mock ValueOperations<String, String> values;

  private ValkeyTicketAdapter adapter;

  @BeforeEach
  void setUp() {
    when(redis.opsForValue()).thenReturn(values);
    adapter = new ValkeyTicketAdapter(redis);
  }

  @Test
  void takeReturnsTheStoredUserId() {
    when(values.getAndDelete("ws:ticket:t")).thenReturn("7");

    assertThat(adapter.take("t")).contains(7L);
  }

  @Test
  void takeOfCorruptValueIsEmpty() {
    when(values.getAndDelete("ws:ticket:t")).thenReturn("not-a-number");

    assertThat(adapter.take("t")).isEmpty();
  }

  @Test
  void takeMapsAnOutageToServiceUnavailable() {
    when(values.getAndDelete(anyString())).thenThrow(new RedisConnectionFailureException("down"));

    assertThatThrownBy(() -> adapter.take("t")).isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void storeMapsAnOutageToServiceUnavailable() {
    doThrow(new RedisConnectionFailureException("down"))
        .when(values)
        .set(anyString(), anyString(), any(Duration.class));

    assertThatThrownBy(() -> adapter.store("t", 7L, Duration.ofSeconds(30)))
        .isInstanceOf(ServiceUnavailableException.class);
  }
}
