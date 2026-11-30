package com.devcool.adapters.out.realtime.immemory;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Single-node backplane: delivers on this node only. P4-T08 replaces it with Valkey pub/sub: a
 * publish-only adapter here, and the subscriber that calls the use case in {@code adapters/in}.
 * Only one {@code RealtimeBackplanePort} bean may exist.
 */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class InProcessBackplaneAdapter implements RealtimeBackplanePort {

  private final DeliverToLocalConnectionsUseCase deliverToLocalConnections;

  /** Lazy: delivery's self-heal unsubscribes through this backplane (a cycle otherwise). */
  public InProcessBackplaneAdapter(
      @Lazy DeliverToLocalConnectionsUseCase deliverToLocalConnections) {
    this.deliverToLocalConnections = deliverToLocalConnections;
  }

  @Override
  public void publish(RealtimeEvent event, String originConnectionId) {
    deliverToLocalConnections.deliver(event, originConnectionId);
  }

  @Override
  public void subscribe(Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  @Override
  public void unsubscribe(Long channelId) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }
}
