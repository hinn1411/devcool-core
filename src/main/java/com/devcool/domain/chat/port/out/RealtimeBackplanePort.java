package com.devcool.domain.chat.port.out;

import com.devcool.domain.chat.model.RealtimeEvent;

/** Fans a committed event out to every node's local connections. At-most-once (ADR-0006). */
public interface RealtimeBackplanePort {
  /** Skips {@code originConnectionId} (null over REST) on the origin node only. */
  void publish(RealtimeEvent event, String originConnectionId);

  /** One local connection joined; the first one makes this node listen on the channel. */
  void subscribe(Long channelId);

  /** One local connection left; the last one stops this node listening. */
  void unsubscribe(Long channelId);
}
