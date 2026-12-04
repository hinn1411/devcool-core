package com.devcool.domain.presence.port.out;

import java.time.Duration;

/**
 * Runs a task once on this node after a delay. Lost if the node stops first: the P4-T11 sweeper
 * covers that.
 */
public interface DelayedTaskPort {

  void schedule(Duration delay, Runnable task);
}
