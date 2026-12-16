package com.devcool.adapters.out.realtime.redis;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** Valkey pub/sub backplane, one topic per channel (ADR-0006): publish, subscribe, listen. */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class RedisBackplaneAdapter implements RealtimeBackplanePort, MessageListener {

  private static final Logger log = LoggerFactory.getLogger(RedisBackplaneAdapter.class);

  static final String TOPIC_PREFIX = "chat:ch:";

  private final RedisMessageListenerContainer container;
  private final ReactiveStringRedisTemplate redis;
  private final BackplaneEnvelopeCodec codec;
  private final StripedLanes lanes;
  private final DeliverToLocalConnectionsUseCase deliverToLocalConnections;
  private final String nodeId;

  /** Local connections per channel. compute keeps count change + (UN)SUBSCRIBE atomic. */
  private final ConcurrentHashMap<Long, Integer> refCounts = new ConcurrentHashMap<>();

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

  /** Local delivery on the channel's lane, then a fire-and-forget PUBLISH. */
  @Override
  public void publish(RealtimeEvent event, String originConnectionId) {
    Long channelId = event.channelId();
    lanes.submit(
        channelId,
        () -> deliverToLocalConnections.deliver(event, originConnectionId),
        event::ephemeral);
    try {
      redis
          .convertAndSend(
              topic(channelId),
              codec.encode(new BackplaneEnvelope(nodeId, originConnectionId, event)))
          .subscribe(null, ex -> logPublishFailure(event, ex));
    } catch (RuntimeException ex) {
      logPublishFailure(event, ex);
    }
  }

  /** 0 → 1 subscribes the topic. */
  @Override
  public void subscribe(Long channelId) {
    refCounts.compute(
        channelId,
        (id, count) -> {
          if (count == null) {
            listen(id);
            return 1;
          }
          return count + 1;
        });
  }

  /** 1 → 0 unsubscribes the topic; absent is a no-op. */
  @Override
  public void unsubscribe(Long channelId) {
    refCounts.computeIfPresent(
        channelId,
        (id, count) -> {
          if (count > 1) {
            return count - 1;
          }
          stopListening(id);
          return null;
        });
  }

  /** Lettuce I/O thread: pick the lane only. */
  @Override
  public void onMessage(Message message, byte[] pattern) {
    String topic = new String(message.getChannel(), UTF_8);
    Long channelId = channelIdOf(topic);
    if (channelId == null) {
      log.warn("Ignored a backplane message on unexpected topic {}", topic);
      return;
    }
    byte[] body = message.getBody();
    // The type is peeked only when the lane is busy: a calm lane parses nothing here.
    lanes.submit(
        channelId,
        () -> deliverRemote(channelId, new String(body, UTF_8)),
        () -> codec.isEphemeral(body));
  }

  /** Drops our own echo; remote connection ids mean nothing here, so none is skipped. */
  private void deliverRemote(Long channelId, String body) {
    codec
        .decode(body)
        .filter(envelope -> !nodeId.equals(envelope.originNodeId()))
        .filter(envelope -> Objects.equals(channelId, envelope.event().channelId()))
        .ifPresent(envelope -> deliverToLocalConnections.deliver(envelope.event(), null));
  }

  // Known limit: runs inside compute and can block ≤2 s while Valkey is down (drill 5).
  private void listen(Long channelId) {
    try {
      container.addMessageListener(this, new ChannelTopic(topic(channelId)));
    } catch (RuntimeException ex) {
      // The container keeps the topic and re-subscribes on recovery.
      log.warn(
          "Backplane subscribe to channel {} failed; will retry: {}", channelId, ex.toString());
    }
  }

  private void stopListening(Long channelId) {
    try {
      container.removeMessageListener(this, new ChannelTopic(topic(channelId)));
    } catch (RuntimeException ex) {
      log.warn("Backplane unsubscribe from channel {} failed: {}", channelId, ex.toString());
    }
  }

  private void logPublishFailure(RealtimeEvent event, Throwable ex) {
    log.warn(
        "Backplane publish of {} in channel {} failed; local delivery still ran: {}",
        event.getClass().getSimpleName(),
        event.channelId(),
        ex.toString());
  }

  static String topic(Long channelId) {
    return TOPIC_PREFIX + channelId;
  }

  private static Long channelIdOf(String topic) {
    if (!topic.startsWith(TOPIC_PREFIX)) {
      return null;
    }
    try {
      return Long.valueOf(topic.substring(TOPIC_PREFIX.length()));
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
