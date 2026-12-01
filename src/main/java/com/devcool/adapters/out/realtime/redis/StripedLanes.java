package com.devcool.adapters.out.realtime.redis;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code lanes} single-threaded executors, each with a queue of {@code capacity}. A key always maps
 * to the same lane, so tasks for one channel run in submission order while channels run in
 * parallel. A full lane drops the task instead of blocking the caller (a Lettuce I/O thread).
 */
public class StripedLanes implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(StripedLanes.class);

  private final ThreadPoolExecutor[] lanes;

  public StripedLanes(int lanes, int capacity) {
    this.lanes = new ThreadPoolExecutor[lanes];
    for (int i = 0; i < lanes; i++) {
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

  /** Returns false (and logs) if the key's lane is full or closed; never blocks. */
  public boolean submit(long key, Runnable task) {
    int lane = Math.floorMod(Long.hashCode(key), lanes.length);
    try {
      lanes[lane].execute(task);
      return true;
    } catch (RejectedExecutionException e) {
      log.warn("Backplane lane {} full or closed: dropped a task for channel {}", lane, key);
      return false;
    }
  }

  /** Lets queued tasks finish for a moment, then stops. */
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
