package com.devcool.adapters.out.realtime.immemory;

import static org.mockito.Mockito.verify;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InProcessBackplaneAdapterTest {

  @Mock private DeliverToLocalConnectionsUseCase deliver;

  @Test
  void publish_deliversOnThisNode_withTheOrigin() {
    RealtimeEvent event =
        new MessageDeletedEvent(42L, 500L, 9L, Instant.parse("2026-11-26T10:00:00Z"));

    new InProcessBackplaneAdapter(deliver).publish(event, "c-1");

    verify(deliver).deliver(event, "c-1");
  }
}
