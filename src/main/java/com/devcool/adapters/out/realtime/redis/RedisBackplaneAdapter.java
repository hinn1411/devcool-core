package com.devcool.adapters.out.realtime.redis;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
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

  private static final Logger log = LoggerFactory.getLogger(RedisBackplaneAdapter.class);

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

  /**
   * Local delivery goes on the channel's lane (same order as remote events, and off the sender's
   * afterCommit thread); the PUBLISH is fire-and-forget, so a Valkey outage never blocks a send.
   */
  @Override
  public void publish(RealtimeEvent event, String originConnectionId) {
    Long channelId = event.channelId();
    lanes.submit(channelId, () -> deliverToLocalConnections.deliver(event, originConnectionId));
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

  /*
   * TODO(human), P4-T08 core (mode B). Reference-count local connections per channel:
   * - 0 → 1: listen(channelId); n → n+1: nothing.
   * - 1 → 0: stopListening(channelId); never below 0 (an unsubscribe without a subscribe is a
   *   no-op).
   * - Change the count and call Valkey in ONE atomic step per channel (ConcurrentHashMap.compute),
   *   or a racing join/leave can end with the node unsubscribed while a tab still listens.
   * - A failed listen() keeps the count: the container holds the topic and re-subscribes it.
   * Tests: RedisBackplaneAdapterTest$ReferenceCounting and $Concurrency, RedisBackplaneIT.
   */
  @Override
  public void subscribe(Long channelId) {
    throw new UnsupportedOperationException("TODO(human): P4-T08 ref-counted subscribe");
  }

  @Override
  public void unsubscribe(Long channelId) {
    throw new UnsupportedOperationException("TODO(human): P4-T08 ref-counted unsubscribe");
  }

  /** Runs on a Lettuce I/O thread: only picks the lane, never decodes or delivers here. */
  @Override
  public void onMessage(Message message, byte[] pattern) {
    String topic = new String(message.getChannel(), UTF_8);
    Long channelId = channelIdOf(topic);
    if (channelId == null) {
      log.warn("Ignored a backplane message on unexpected topic {}", topic);
      return;
    }
    byte[] body = message.getBody();
    lanes.submit(channelId, () -> deliverRemote(channelId, new String(body, UTF_8)));
  }

  /** On the lane: drop our own echo; a remote origin connection is no local connection. */
  private void deliverRemote(Long channelId, String body) {
    codec
        .decode(body)
        .filter(envelope -> !nodeId.equals(envelope.originNodeId()))
        .filter(envelope -> Objects.equals(channelId, envelope.event().channelId()))
        .ifPresent(envelope -> deliverToLocalConnections.deliver(envelope.event(), null));
  }

  /** SUBSCRIBE; may block up to the container's registration wait (2 s) when Valkey is down. */
  private void listen(Long channelId) {
    try {
      container.addMessageListener(this, new ChannelTopic(topic(channelId)));
    } catch (RuntimeException ex) {
      // The container keeps the topic and subscribes it again once Valkey is back.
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
