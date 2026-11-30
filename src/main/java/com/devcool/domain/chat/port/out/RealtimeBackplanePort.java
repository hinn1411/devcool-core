package com.devcool.domain.chat.port.out;

import com.devcool.domain.chat.model.RealtimeEvent;

/** Fans a committed event out to every node's local connections. At-most-once (ADR-0006). */
public interface RealtimeBackplanePort {
  /** {@code originConnectionId} is skipped on delivery; null over REST. */
  void publish(RealtimeEvent event, String originConnectionId);
}
