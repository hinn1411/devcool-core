package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Valkey pub/sub backplane, one topic per channel (ADR-0006). Both directions of the transport live
 * here: publishing, the reference-counted per-channel subscription, and the listener that hands
 * each message to a lane and then to {@link DeliverToLocalConnectionsUseCase}.
 */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class RedisBackplaneAdapter implements RealtimeBackplanePort, MessageListener {

  static final String TOPIC_PREFIX = "chat:ch:";

  private final RedisMessageListenerContainer container;
  private final ReactiveStringRedisTemplate redis;
  private final BackplaneEnvelopeCodec codec;
  private final StripedLanes lanes;
  private final DeliverToLocalConnectionsUseCase deliverToLocalConnections;
  private final String nodeId;

  public RedisBackplaneAdapter(
      RedisMessageListenerContainer container,
      ReactiveStringRedisTemplate redis,
      BackplaneEnvelopeCodec codec,
      StripedLanes lanes,
      DeliverToLocalConnectionsUseCase deliverToLocalConnections,
      String nodeId) {
    this.container = container;
    this.redis = redis;
    this.codec = codec;
    this.lanes = lanes;
    this.deliverToLocalConnections = deliverToLocalConnections;
    this.nodeId = nodeId;
  }

  @Override
  public void publish(RealtimeEvent event, String originConnectionId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  @Override
  public void subscribe(Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  @Override
  public void unsubscribe(Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  /** Runs on a Lettuce I/O thread: only picks the lane, never delivers here. */
  @Override
  public void onMessage(Message message, byte[] pattern) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }
}
