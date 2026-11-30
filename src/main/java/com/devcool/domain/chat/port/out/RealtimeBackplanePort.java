package com.devcool.domain.chat.port.out;

import com.devcool.domain.chat.model.RealtimeEvent;

/** Fans a committed event out to every node's local connections. At-most-once (ADR-0006). */
public interface RealtimeBackplanePort {
  /**
   * {@code originConnectionId} is skipped on delivery; null over REST. It is only unique on its own
   * node (Tomcat ids are a per-JVM counter), so it is skipped on the origin node only.
   */
  void publish(RealtimeEvent event, String originConnectionId);

  /**
   * One local connection joined {@code channelId}. Reference-counted: this node starts listening on
   * the channel's topic on the first call only.
   */
  void subscribe(Long channelId);

  /** One local connection left {@code channelId}; this node stops listening after the last one. */
  void unsubscribe(Long channelId);
}
