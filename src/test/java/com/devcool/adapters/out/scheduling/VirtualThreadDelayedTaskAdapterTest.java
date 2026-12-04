package com.devcool.adapters.out.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** P4-T10 slice C: the node-local grace timer behind DelayedTaskPort. */
class VirtualThreadDelayedTaskAdapterTest {

  private final VirtualThreadDelayedTaskAdapter adapter = new VirtualThreadDelayedTaskAdapter();

  @AfterEach
  void close() {
    adapter.close();
  }

  @Test
  void runsTheTaskOnceDueOnAVirtualThread() {
    CountDownLatch ran = new CountDownLatch(1);
    AtomicBoolean virtual = new AtomicBoolean();

    adapter.schedule(
        Duration.ofMillis(50),
        () -> {
          virtual.set(Thread.currentThread().isVirtual());
          ran.countDown();
        });

    await().atMost(Duration.ofSeconds(2)).until(() -> ran.getCount() == 0);
    assertThat(virtual).isTrue();
  }

  @Test
  void aFailingTaskDoesNotStopLaterOnes() {
    CountDownLatch ran = new CountDownLatch(1);

    adapter.schedule(
        Duration.ofMillis(10),
        () -> {
          throw new IllegalStateException("boom");
        });
    adapter.schedule(Duration.ofMillis(50), ran::countDown);

    await().atMost(Duration.ofSeconds(2)).until(() -> ran.getCount() == 0);
  }
}
