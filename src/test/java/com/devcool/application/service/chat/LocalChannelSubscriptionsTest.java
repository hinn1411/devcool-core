package com.devcool.application.service.chat;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T08: the backplane hears one subscribe/unsubscribe per connection that really changed. */
@ExtendWith(MockitoExtension.class)
class LocalChannelSubscriptionsTest {

  @Mock private ConnectionRegistryPort registry;
  @Mock private RealtimeBackplanePort backplane;
  @InjectMocks private LocalChannelSubscriptions subscriptions;

  @Test
  void subscribe_added_subscribesTheBackplaneOnce() {
    when(registry.subscribe("c-1", 42L)).thenReturn(true);

    subscriptions.subscribe("c-1", 42L);

    verify(backplane).subscribe(42L);
  }

  @Test
  void subscribe_notAdded_leavesTheBackplaneAlone() {
    when(registry.subscribe("c-1", 42L)).thenReturn(false);

    subscriptions.subscribe("c-1", 42L);

    verify(backplane, never()).subscribe(anyLong());
  }

  @Test
  void unsubscribe_removed_unsubscribesTheBackplaneOnce() {
    when(registry.unsubscribe("c-1", 42L)).thenReturn(true);

    subscriptions.unsubscribe("c-1", 42L);

    verify(backplane).unsubscribe(42L);
  }

  @Test
  void unsubscribe_notInChannel_leavesTheBackplaneAlone() {
    when(registry.unsubscribe("c-1", 42L)).thenReturn(false);

    subscriptions.unsubscribe("c-1", 42L);

    verify(backplane, never()).unsubscribe(anyLong());
  }

  @Test
  void removeConnection_unsubscribesEveryChannelItLeft() {
    when(registry.removeConnection("c-1")).thenReturn(Set.of(42L, 43L));

    subscriptions.removeConnection("c-1");

    verify(backplane).unsubscribe(42L);
    verify(backplane).unsubscribe(43L);
  }

  @Test
  void unsubscribeUser_unsubscribesOncePerConnectionRemoved() {
    when(registry.unsubscribeUser(7L, 42L)).thenReturn(2);

    subscriptions.unsubscribeUser(7L, 42L);

    verify(backplane, times(2)).unsubscribe(42L);
  }

  @Test
  void unsubscribeUser_noConnections_leavesTheBackplaneAlone() {
    when(registry.unsubscribeUser(7L, 42L)).thenReturn(0);

    subscriptions.unsubscribeUser(7L, 42L);

    verify(backplane, never()).unsubscribe(anyLong());
  }

  /** Criterion 2: a disconnect racing a SUBSCRIBE must not strand the topic. */
  @Test
  void disconnectRacingSubscribe_unsubscribesTheBackplaneAfterItsSubscribe() throws Exception {
    ExecutorService other = Executors.newSingleThreadExecutor();
    try {
      when(registry.removeConnection("c-1")).thenReturn(Set.of(42L));
      when(registry.subscribe("c-1", 42L))
          .thenAnswer(
              inv -> {
                // The disconnect sees the new membership before backplane.subscribe runs.
                Future<?> disconnect = other.submit(() -> subscriptions.removeConnection("c-1"));
                try {
                  disconnect.get(200, MILLISECONDS);
                } catch (TimeoutException blockedByTheChannelLock) {
                  // expected once the pair is atomic
                }
                return true;
              });

      subscriptions.subscribe("c-1", 42L);

      other.shutdown();
      assertThat(other.awaitTermination(5, SECONDS)).isTrue();
    } finally {
      other.shutdownNow();
    }
    InOrder order = inOrder(backplane);
    order.verify(backplane).subscribe(42L);
    order.verify(backplane).unsubscribe(42L);
  }
}
