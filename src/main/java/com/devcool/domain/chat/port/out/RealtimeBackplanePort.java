package com.devcool.domain.chat.port.out;

import com.devcool.domain.chat.model.RealtimeEvent;

/** Fans a committed event out to every node's local connections. At-most-once (ADR-0006). */
public interface RealtimeBackplanePort {
  /**
   * {@code originConnectionId} is skipped on delivery; null over REST. It is only unique on its own
   * node (Tomcat ids are a per-JVM counter), so a cross-node adapter must carry the origin node id
   * too and skip only on both (P4-T08).
   */
  void publish(RealtimeEvent event, String originConnectionId);
}
