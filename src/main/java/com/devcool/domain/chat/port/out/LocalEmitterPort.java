package com.devcool.domain.chat.port.out;

import com.devcool.domain.chat.model.RealtimeEvent;

/** Writes to one connection held by this node. At-most-once push (ADR-0006). */
public interface LocalEmitterPort {
  void send(String connectionId, RealtimeEvent event);
}
