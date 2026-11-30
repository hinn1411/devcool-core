package com.devcool.domain.chat.port.in;

import com.devcool.domain.chat.model.RealtimeEvent;

/**
 * Pushes an event to this node's connections in its channel whose users are still members. Called
 * by the backplane on every node (ADR-0006). Never throws.
 */
public interface DeliverToLocalConnectionsUseCase {
  void deliver(RealtimeEvent event, String originConnectionId);
}
