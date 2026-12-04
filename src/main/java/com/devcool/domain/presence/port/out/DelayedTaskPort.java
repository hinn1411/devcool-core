package com.devcool.domain.presence.port.out;

import java.time.Duration;

/** Runs a task once on this node after a delay; lost if the node stops (P4-T11 sweeps). */
public interface DelayedTaskPort {

  void schedule(Duration delay, Runnable task);
}
