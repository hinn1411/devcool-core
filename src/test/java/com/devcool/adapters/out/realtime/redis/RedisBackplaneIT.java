package com.devcool.adapters.out.realtime.redis;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.cluster.api.async.RedisClusterAsyncCommands;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * P4-T08 criteria 1 and 3 against real Valkey: two adapters with different node ids stand in for
 * two ECS tasks. The full two-context IT is P4-T16.
 */
class RedisBackplaneIT extends AbstractIntegrationTest {

  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired RedisConnectionFactory connectionFactory;
  @Autowired ReactiveStringRedisTemplate reactiveRedis;
  @Autowired StringRedisTemplate redis;
  @Autowired ObjectMapper objectMapper;

  private final List<AutoCloseable> cleanup = new ArrayList<>();

  /** The shared container may be reused across runs: pick a channel nobody else uses. */
  private final long channelId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);

  private final String topic = "chat:ch:" + channelId;

  @AfterEach
  void tearDown() throws Exception {
    for (AutoCloseable c : cleanup) {
      c.close();
    }
  }

  private record Node(RedisBackplaneAdapter adapter, DeliverToLocalConnectionsUseCase deliver) {}

  private Node node(String nodeId) throws Exception {
    RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    container.setConnectionFactory(connectionFactory);
    container.setTaskExecutor(new SyncTaskExecutor());
    container.afterPropertiesSet();
    container.start();
    StripedLanes lanes = new StripedLanes(2, 100);
    cleanup.add(container::destroy);
    cleanup.add(lanes);
    DeliverToLocalConnectionsUseCase deliver = mock(DeliverToLocalConnectionsUseCase.class);
    return new Node(
        new RedisBackplaneAdapter(
            container,
            reactiveRedis,
            new BackplaneEnvelopeCodec(objectMapper),
            lanes,
            deliver,
            nodeId),
        deliver);
  }

  /** PUBSUB NUMSUB through Lettuce's typed API (the raw execute() can't map the array reply). */
  @SuppressWarnings("unchecked")
  private long subscribers() {
    return redis.execute(
        (RedisCallback<Long>)
            c -> {
              try {
                return ((RedisClusterAsyncCommands<byte[], byte[]>) c.getNativeConnection())
                    .pubsubNumsub(topic.getBytes(UTF_8))
                    .get(5, TimeUnit.SECONDS)
                    .values()
                    .iterator()
                    .next();
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
            });
  }

  @Test
  void nodeSubscribesTheTopicOnce_andUnsubscribesAfterItsLastConnection() throws Exception {
    Node a = node("node-a");

    a.adapter().subscribe(channelId);
    a.adapter().subscribe(channelId);
    await().atMost(WAIT).until(() -> subscribers() == 1);

    a.adapter().unsubscribe(channelId);
    assertThat(subscribers()).isEqualTo(1);

    a.adapter().unsubscribe(channelId);
    await().atMost(WAIT).until(() -> subscribers() == 0);
  }

  @Test
  void publishOnOneNode_reachesTheOther_andTheOriginDeliversOnce() throws Exception {
    Node a = node("node-a");
    Node b = node("node-b");
    a.adapter().subscribe(channelId);
    b.adapter().subscribe(channelId);
    await().atMost(WAIT).until(() -> subscribers() == 2);
    RealtimeEvent event = new MessageDeletedEvent(channelId, 500L, 9L, Instant.now());

    a.adapter().publish(event, "c-1");

    verify(b.deliver(), timeout(WAIT.toMillis())).deliver(event, null);
    verify(a.deliver(), timeout(WAIT.toMillis())).deliver(event, "c-1");
    // A's own echo has arrived by now too (same topic, same Valkey): it must stay dropped.
    await()
        .during(Duration.ofMillis(500))
        .atMost(WAIT)
        .untilAsserted(() -> verify(a.deliver(), times(1)).deliver(any(), any()));
  }
}
