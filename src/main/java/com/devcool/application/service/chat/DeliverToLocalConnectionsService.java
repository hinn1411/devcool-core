package com.devcool.application.service.chat;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.LocalEmitterPort;
import com.devcool.domain.member.port.out.MemberPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class DeliverToLocalConnectionsService implements DeliverToLocalConnectionsUseCase {

  private final ConnectionRegistryPort connectionRegistryPort;
  private final MemberPort memberPort;
  private final LocalEmitterPort localEmitterPort;

  @Override
  public void deliver(RealtimeEvent event, String originConnectionId) {
    throw new UnsupportedOperationException();
  }
}
