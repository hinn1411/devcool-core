package com.devcool.adapters.out.realtime.immemory;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Single-node backplane: delivers on this node only. P4-T08 replaces it with Valkey pub/sub: a
 * publish-only adapter here, and the subscriber that calls the use case in {@code adapters/in}.
 * Only one {@code RealtimeBackplanePort} bean may exist.
 */
@Component
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class InProcessBackplaneAdapter implements RealtimeBackplanePort {

  private final DeliverToLocalConnectionsUseCase deliverToLocalConnections;

  @Override
  public void publish(RealtimeEvent event, String originConnectionId) {
    deliverToLocalConnections.deliver(event, originConnectionId);
  }
}
