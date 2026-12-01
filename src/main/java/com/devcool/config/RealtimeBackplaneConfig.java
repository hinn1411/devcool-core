package com.devcool.config;

import com.devcool.adapters.out.realtime.redis.BackplaneEnvelopeCodec;
import com.devcool.adapters.out.realtime.redis.RedisBackplaneAdapter;
import com.devcool.adapters.out.realtime.redis.StripedLanes;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** Valkey pub/sub backplane wiring (P4-T08, ADR-0006). The only RealtimeBackplanePort bean. */
@Configuration
public class RealtimeBackplaneConfig {

  private static final Logger log = LoggerFactory.getLogger(RealtimeBackplaneConfig.class);

  /** Unique per JVM: Tomcat connection ids are a per-JVM counter, so they need a node id. */
  @Bean
  String backplaneNodeId() {
    String nodeId = UUID.randomUUID().toString();
    log.info("Backplane node id {}", nodeId);
    return nodeId;
  }

  /**
   * Runs the container's subscription recovery. Without a scheduler the container sleeps the
   * recovery interval on whichever thread hit the failure (a WebSocket thread, say).
   */
  @Bean(destroyMethod = "shutdownNow")
  ScheduledExecutorService backplaneRecoveryScheduler() {
    return Executors.newSingleThreadScheduledExecutor(
        Thread.ofVirtual().name("backplane-recovery").factory());
  }

  /** Dispatch stays on the Lettuce thread (sync); the adapter hands off to its lanes at once. */
  @Bean
  RedisMessageListenerContainer backplaneListenerContainer(
      RedisConnectionFactory connectionFactory,
      ScheduledExecutorService backplaneRecoveryScheduler) {
    RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    container.setConnectionFactory(connectionFactory);
    container.setTaskExecutor(new SyncTaskExecutor());
    container.setSubscriptionExecutor(backplaneRecoveryScheduler);
    return container;
  }

  @Bean(destroyMethod = "close")
  StripedLanes backplaneLanes(
      @Value("${devcool.realtime.backplane.lanes:8}") int lanes,
      @Value("${devcool.realtime.backplane.lane-capacity:1000}") int capacity) {
    return new StripedLanes(lanes, capacity);
  }

  /** Lazy delivery: its self-heal unsubscribes through this backplane (a bean cycle otherwise). */
  @Bean
  RedisBackplaneAdapter redisBackplaneAdapter(
      RedisMessageListenerContainer backplaneListenerContainer,
      ReactiveStringRedisTemplate reactiveStringRedisTemplate,
      ObjectMapper objectMapper,
      StripedLanes backplaneLanes,
      @Lazy DeliverToLocalConnectionsUseCase deliverToLocalConnections,
      String backplaneNodeId) {
    return new RedisBackplaneAdapter(
        backplaneListenerContainer,
        reactiveStringRedisTemplate,
        new BackplaneEnvelopeCodec(objectMapper),
        backplaneLanes,
        deliverToLocalConnections,
        backplaneNodeId);
  }
}
