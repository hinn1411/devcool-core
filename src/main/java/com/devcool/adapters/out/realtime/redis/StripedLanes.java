package com.devcool.adapters.out.realtime.redis;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * N single-thread lanes with bounded queues. One key → one lane, so a channel's tasks keep their
 * order. A full lane drops the task; past half full it also drops droppable ones (TYPING, PRESENCE)
 * first. It never blocks the caller (a Lettuce I/O thread).
 */
public class StripedLanes implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(StripedLanes.class);

  private static final long WARN_EVERY_NANOS = TimeUnit.SECONDS.toNanos(10);

  private final ThreadPoolExecutor[] lanes;
  private final AtomicLong[] dropped;
  private final AtomicLong[] lastWarnNanos;

  /** Queued tasks past which droppable ones are refused: half the capacity. */
  private final int shedAbove;

  public StripedLanes(int lanes, int capacity) {
    this.shedAbove = capacity / 2;
    this.lanes = new ThreadPoolExecutor[lanes];
    this.dropped = new AtomicLong[lanes];
    this.lastWarnNanos = new AtomicLong[lanes];
    long neverWarned = System.nanoTime() - WARN_EVERY_NANOS;
    for (int i = 0; i < lanes; i++) {
      this.dropped[i] = new AtomicLong();
      this.lastWarnNanos[i] = new AtomicLong(neverWarned);
      this.lanes[i] =
          new ThreadPoolExecutor(
              1,
              1,
              0,
              TimeUnit.MILLISECONDS,
              new ArrayBlockingQueue<>(capacity),
              Thread.ofVirtual().name("backplane-lane-" + i).factory(),
              new ThreadPoolExecutor.AbortPolicy());
    }
  }

  /**
   * As {@link #submit(long, Runnable)}, but past half full the lane also refuses the task when
   * {@code droppable} says so. {@code droppable} is only evaluated past half full.
   */
  public boolean submit(long key, Runnable task, BooleanSupplier droppable) {
    int lane = laneOf(key);
    if (lanes[lane].getQueue().size() > shedAbove && droppable.getAsBoolean()) {
      warnAtMostEvery10s(lane);
      return false;
    }
    return execute(lane, task);
  }

  /** False if the key's lane is full or closed; never blocks. */
  public boolean submit(long key, Runnable task) {
    return execute(laneOf(key), task);
  }

  private int laneOf(long key) {
    return Math.floorMod(Long.hashCode(key), lanes.length);
  }

  private boolean execute(int lane, Runnable task) {
    try {
      lanes[lane].execute(task);
      return true;
    } catch (RejectedExecutionException e) {
      warnAtMostEvery10s(lane);
      return false;
    }
  }

  /** One line per lane per 10 s with the count: a flood can't spam logs on the I/O thread. */
  private void warnAtMostEvery10s(int lane) {
    long count = dropped[lane].incrementAndGet();
    long now = System.nanoTime();
    long last = lastWarnNanos[lane].get();
    if (now - last >= WARN_EVERY_NANOS && lastWarnNanos[lane].compareAndSet(last, now)) {
      log.warn("Backplane lane {} busy, full or closed: dropped {} task(s)", lane, count);
      dropped[lane].addAndGet(-count);
    }
  }

  /** Up to 5 s for queued tasks, then stop. */
  @Override
  public void close() {
    for (ThreadPoolExecutor lane : lanes) {
      lane.shutdown();
    }
    for (ThreadPoolExecutor lane : lanes) {
      try {
        if (!lane.awaitTermination(5, TimeUnit.SECONDS)) {
          lane.shutdownNow();
        }
      } catch (InterruptedException e) {
        lane.shutdownNow();
        Thread.currentThread().interrupt();
      }
    }
  }
}
