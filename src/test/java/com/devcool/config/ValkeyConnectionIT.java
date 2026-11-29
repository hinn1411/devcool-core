package com.devcool.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** Wiring test: the app's Lettuce client reaches the shared Valkey container (P4-T05). */
class ValkeyConnectionIT extends AbstractIntegrationTest {

  @Autowired StringRedisTemplate redis;
  @Autowired RedisConnectionFactory connectionFactory;

  @Test
  void setThenGet_roundTripsThroughValkey() {
    String key = "it:p4t05:" + UUID.randomUUID();

    redis.opsForValue().set(key, "hello", Duration.ofMinutes(1));

    assertThat(redis.opsForValue().get(key)).isEqualTo("hello");
  }

  @Test
  void publish_reachesASubscriberOnTheChannel() throws Exception {
    String channel = "it:p4t05:ch:" + UUID.randomUUID();
    List<String> received = new CopyOnWriteArrayList<>();
    RedisMessageListenerContainer listeners = new RedisMessageListenerContainer();
    listeners.setConnectionFactory(connectionFactory);
    listeners.addMessageListener(
        (message, pattern) -> received.add(new String(message.getBody())),
        new ChannelTopic(channel));
    listeners.afterPropertiesSet();
    listeners.start();
    try {
      // At-most-once: re-publish until the subscription is live.
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(
              () -> {
                redis.convertAndSend(channel, "ping");
                assertThat(received).contains("ping");
              });
    } finally {
      listeners.destroy();
    }
  }
}
