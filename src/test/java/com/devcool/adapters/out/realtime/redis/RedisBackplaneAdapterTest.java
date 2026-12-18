package com.devcool.adapters.out.realtime.redis;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.PresenceEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.Topic;
import reactor.core.publisher.Mono;

/** P4-T08: ref-counted topic subscription, origin-aware listener, non-blocking publish. */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class RedisBackplaneAdapterTest {

  private static final String NODE = "node-a";
  private static final String OTHER_NODE = "node-b";
  private static final RealtimeEvent EVENT =
      new MessageDeletedEvent(42L, 500L, 9L, Instant.parse("2026-11-30T10:00:00Z"));

  @Mock private RedisMessageListenerContainer container;
  @Mock private ReactiveStringRedisTemplate redis;
  @Mock private StripedLanes lanes;
  @Mock private DeliverToLocalConnectionsUseCase deliver;

  private final BackplaneEnvelopeCodec codec =
      new BackplaneEnvelopeCodec(JsonMapper.builder().findAndAddModules().build());
  private RedisBackplaneAdapter adapter;

  @BeforeEach
  void setUp() {
    adapter = new RedisBackplaneAdapter(container, redis, codec, lanes, deliver, NODE);
  }

  private static Topic topic(long channelId) {
    return argThat(t -> t != null && t.getTopic().equals("chat:ch:" + channelId));
  }

  /** Criterion 1: one SUBSCRIBE per channel per node, UNSUBSCRIBE only after the last leaves. */
  @Nested
  class ReferenceCounting {

    @Test
    void firstConnection_subscribesTheTopicOnce() {
      adapter.subscribe(42L);
      adapter.subscribe(42L);

      verify(container, times(1)).addMessageListener(eq(adapter), topic(42L));
    }

    @Test
    void unsubscribesOnlyAfterTheLastConnectionLeaves() {
      adapter.subscribe(42L);
      adapter.subscribe(42L);

      adapter.unsubscribe(42L);
      verify(container, never()).removeMessageListener(any(), any(Topic.class));

      adapter.unsubscribe(42L);
      verify(container, times(1)).removeMessageListener(eq(adapter), topic(42L));
    }

    @Test
    void channelsAreCountedSeparately() {
      adapter.subscribe(42L);
      adapter.subscribe(43L);

      adapter.unsubscribe(43L);

      verify(container).removeMessageListener(eq(adapter), topic(43L));
      verify(container, never()).removeMessageListener(eq(adapter), topic(42L));
    }

    @Test
    void unsubscribeWithoutSubscribe_neverGoesBelowZero() {
      adapter.unsubscribe(42L);
      adapter.subscribe(42L);

      verify(container, never()).removeMessageListener(any(), any(Topic.class));
      verify(container, times(1)).addMessageListener(eq(adapter), topic(42L));
    }

    @Test
    void resubscribesAfterTheChannelEmptied() {
      adapter.subscribe(42L);
      adapter.unsubscribe(42L);
      adapter.subscribe(42L);

      verify(container, times(2)).addMessageListener(eq(adapter), topic(42L));
    }

    @Test
    void valkeyDownOnSubscribe_doesNotThrow_andKeepsTheCount() {
      // The container keeps the topic and re-subscribes it when Valkey is back.
      doThrow(new IllegalStateException("Subscription registration timeout exceeded"))
          .when(container)
          .addMessageListener(eq(adapter), topic(42L));

      assertThatCode(() -> adapter.subscribe(42L)).doesNotThrowAnyException();
      adapter.unsubscribe(42L);

      verify(container, times(1)).removeMessageListener(eq(adapter), topic(42L));
    }
  }

  /** Criterion 2: racing joins and leaves never strand a channel. */
  @Nested
  class Concurrency {

    private static final int THREADS = 20;

    @Test
    void racingJoinsAndLeaves_alternateSubscribeAndUnsubscribe() throws Exception {
      List<String> calls = Collections.synchronizedList(new ArrayList<>());
      doAnswer(inv -> calls.add("add"))
          .when(container)
          .addMessageListener(eq(adapter), any(Topic.class));
      doAnswer(inv -> calls.add("remove"))
          .when(container)
          .removeMessageListener(eq(adapter), any(Topic.class));

      race(
          () -> {
            adapter.subscribe(42L);
            adapter.unsubscribe(42L);
          });

      // Count back to 0 → unsubscribed; never two adds or two removes in a row.
      assertThat(calls).isNotEmpty().startsWith("add").endsWith("remove");
      for (int i = 1; i < calls.size(); i++) {
        assertThat(calls.get(i)).as("call %d", i).isNotEqualTo(calls.get(i - 1));
      }
    }

    @Test
    void racingJoins_subscribeExactlyOnce() throws Exception {
      race(() -> adapter.subscribe(42L));

      verify(container, times(1)).addMessageListener(eq(adapter), topic(42L));
      verify(container, never()).removeMessageListener(any(), any(Topic.class));
    }

    private void race(Runnable body) throws InterruptedException {
      CountDownLatch start = new CountDownLatch(1);
      ExecutorService pool = Executors.newFixedThreadPool(THREADS);
      try {
        for (int i = 0; i < THREADS; i++) {
          pool.submit(
              () -> {
                start.await();
                body.run();
                return null;
              });
        }
        start.countDown();
      } finally {
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
      }
    }
  }

  /** Criteria 3–5: the listener only picks a lane; the lane drops echoes and delivers the rest. */
  @Nested
  class Listener {

    private Message onTopic(String channel, String body) {
      return new DefaultMessage(channel.getBytes(UTF_8), body.getBytes(UTF_8));
    }

    private Runnable handedToLane(long channelId) {
      ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
      verify(lanes).submit(eq(channelId), task.capture(), any());
      return task.getValue();
    }

    private BooleanSupplier droppable(long channelId) {
      ArgumentCaptor<BooleanSupplier> droppable = ArgumentCaptor.forClass(BooleanSupplier.class);
      verify(lanes).submit(eq(channelId), any(), droppable.capture());
      return droppable.getValue();
    }

    /** P4-T13b #3: a remote TYPING is shed first when the lane is busy. */
    @Test
    void remoteTyping_isDroppable() {
      adapter.onMessage(
          onTopic(
              "chat:ch:42",
              codec.encode(new BackplaneEnvelope(OTHER_NODE, "c-3", new TypingEvent(42L, 7L)))),
          null);

      assertThat(droppable(42L).getAsBoolean()).isTrue();
    }

    @Test
    void remoteMessageEvent_isNotDroppable() {
      adapter.onMessage(
          onTopic("chat:ch:42", codec.encode(new BackplaneEnvelope(OTHER_NODE, "c-3", EVENT))),
          null);

      assertThat(droppable(42L).getAsBoolean()).isFalse();
    }

    @Test
    void neverDeliversOnTheListenerThread() {
      adapter.onMessage(
          onTopic("chat:ch:42", codec.encode(new BackplaneEnvelope(OTHER_NODE, "c-3", EVENT))),
          null);

      handedToLane(42L);
      verifyNoInteractions(deliver);
    }

    @Test
    void fromAnotherNode_deliversWithoutSkippingAnyLocalConnection() {
      // "c-3" is a connection on node-b; a local "c-3" is someone else and must get the push.
      adapter.onMessage(
          onTopic("chat:ch:42", codec.encode(new BackplaneEnvelope(OTHER_NODE, "c-3", EVENT))),
          null);

      handedToLane(42L).run();

      verify(deliver).deliver(EVENT, null);
    }

    @Test
    void ownEcho_isDropped() {
      adapter.onMessage(
          onTopic("chat:ch:42", codec.encode(new BackplaneEnvelope(NODE, "c-1", EVENT))), null);

      handedToLane(42L).run();

      verifyNoInteractions(deliver);
    }

    @Test
    void malformedBody_isDroppedWithoutThrowing() {
      adapter.onMessage(onTopic("chat:ch:42", "{not json"), null);

      assertThatCode(() -> handedToLane(42L).run()).doesNotThrowAnyException();
      verifyNoInteractions(deliver);
    }

    @Test
    void unexpectedTopic_isIgnored() {
      assertThatCode(() -> adapter.onMessage(onTopic("chat:ch:abc", "{}"), null))
          .doesNotThrowAnyException();

      verify(lanes, never()).submit(anyLong(), any(), any());
    }
  }

  /** Criteria 3 and 6: deliver locally on the channel's lane, then PUBLISH without blocking. */
  @Nested
  class Publish {

    private Runnable localDelivery() {
      ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
      verify(lanes).submit(eq(42L), task.capture(), any());
      return task.getValue();
    }

    private boolean droppable() {
      ArgumentCaptor<BooleanSupplier> droppable = ArgumentCaptor.forClass(BooleanSupplier.class);
      verify(lanes).submit(eq(42L), any(), droppable.capture());
      return droppable.getValue().getAsBoolean();
    }

    /** P4-T13b #3: TYPING and PRESENCE are shed first; everything else waits for a full lane. */
    @Test
    void typingAndPresence_areDroppable() {
      when(redis.convertAndSend(anyString(), anyString())).thenReturn(Mono.just(1L));

      adapter.publish(new TypingEvent(42L, 7L), "c-1");
      assertThat(droppable()).isTrue();

      clearInvocations(lanes);
      adapter.publish(PresenceEvent.online(42L, 7L), "c-1");
      assertThat(droppable()).isTrue();
    }

    @Test
    void messageEvents_areNotDroppable() {
      when(redis.convertAndSend(anyString(), anyString())).thenReturn(Mono.just(1L));

      adapter.publish(EVENT, "c-1");

      assertThat(droppable()).isFalse();
    }

    @Test
    void deliversLocallyOnTheLane_skippingTheOriginConnection() {
      when(redis.convertAndSend(anyString(), anyString())).thenReturn(Mono.just(1L));

      adapter.publish(EVENT, "c-1");

      verifyNoInteractions(deliver);
      localDelivery().run();
      verify(deliver).deliver(EVENT, "c-1");
    }

    @Test
    void publishesAnEnvelopeWithThisNodeAsOrigin() {
      when(redis.convertAndSend(anyString(), anyString())).thenReturn(Mono.just(1L));

      adapter.publish(EVENT, "c-1");

      ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
      verify(redis).convertAndSend(eq("chat:ch:42"), payload.capture());
      assertThat(codec.decode(payload.getValue()))
          .contains(new BackplaneEnvelope(NODE, "c-1", EVENT));
    }

    @Test
    void valkeyDown_logsAndStillDeliversLocally(CapturedOutput output) {
      when(redis.convertAndSend(anyString(), anyString()))
          .thenReturn(Mono.error(new RedisConnectionFailureException("down")));

      assertThatCode(() -> adapter.publish(EVENT, "c-1")).doesNotThrowAnyException();

      localDelivery();
      assertThat(output).contains("Backplane publish");
    }

    @Test
    void publishThrowingAtOnce_stillDeliversLocally() {
      when(redis.convertAndSend(anyString(), anyString()))
          .thenThrow(new RedisConnectionFailureException("down"));

      assertThatCode(() -> adapter.publish(EVENT, "c-1")).doesNotThrowAnyException();

      localDelivery();
    }
  }
}
