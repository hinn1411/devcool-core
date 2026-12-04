package com.devcool.adapters.out.scheduling;

import com.devcool.domain.presence.port.out.DelayedTaskPort;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * One scheduler thread hands each due task to its own virtual thread, so slow tasks don't queue.
 */
@Component
public class VirtualThreadDelayedTaskAdapter implements DelayedTaskPort, AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(VirtualThreadDelayedTaskAdapter.class);

  private final ScheduledExecutorService scheduler =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofVirtual().name("delayed-task-scheduler").factory());

  @Override
  public void schedule(Duration delay, Runnable task) {
    scheduler.schedule(
        () -> Thread.ofVirtual().name("delayed-task").start(() -> runQuietly(task)),
        delay.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  /** Drops pending tasks (P4-T11 sweeps). */
  @Override
  public void close() {
    scheduler.shutdownNow();
  }

  private static void runQuietly(Runnable task) {
    try {
      task.run();
    } catch (RuntimeException ex) {
      log.warn("Delayed task failed", ex);
    }
  }
}
