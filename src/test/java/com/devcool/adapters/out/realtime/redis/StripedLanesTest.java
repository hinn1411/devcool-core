package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** P4-T08 criterion 5: one channel's events stay in order; a full lane drops, never blocks. */
class StripedLanesTest {

  @Test
  void sameKey_runsInSubmissionOrder() {
    List<Integer> ran = new CopyOnWriteArrayList<>();
    try (StripedLanes lanes = new StripedLanes(4, 1_000)) {
      IntStream.range(0, 200).forEach(i -> lanes.submit(42L, () -> ran.add(i)));

      await().atMost(Duration.ofSeconds(5)).until(() -> ran.size() == 200);
    }

    assertThat(ran).isSorted();
  }

  @Test
  void runsTheTaskOffTheCallingThread() {
    List<Thread> ranOn = new CopyOnWriteArrayList<>();
    try (StripedLanes lanes = new StripedLanes(2, 10)) {
      assertThat(lanes.submit(7L, () -> ranOn.add(Thread.currentThread()))).isTrue();

      await().atMost(Duration.ofSeconds(5)).until(() -> ranOn.size() == 1);
    }

    assertThat(ranOn.getFirst()).isNotSameAs(Thread.currentThread());
  }

  @Test
  void fullLane_dropsTheTaskWithoutBlocking() throws InterruptedException {
    CountDownLatch busy = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (StripedLanes lanes = new StripedLanes(1, 1)) {
      lanes.submit(
          1L,
          () -> {
            busy.countDown();
            awaitQuietly(release);
          });
      assertThat(busy.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(lanes.submit(1L, () -> {})).as("fills the queue").isTrue();

      // A blocking submit would hang here until release; a dropping one returns at once.
      assertThat(lanes.submit(1L, () -> {})).as("lane full").isFalse();

      release.countDown();
    }
  }

  @Test
  void closedLanes_dropNewTasks() {
    StripedLanes lanes = new StripedLanes(1, 10);
    lanes.close();

    assertThat(lanes.submit(1L, () -> {})).isFalse();
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
