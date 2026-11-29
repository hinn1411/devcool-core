package com.devcool.application.service;

import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.in.IssueTicketUseCase;
import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.domain.auth.port.out.TicketPort;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TicketService implements IssueTicketUseCase, RedeemTicketUseCase {

  private final TicketPort ticketPort;

  @Override
  public Ticket issue(Long userId) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Long> redeem(String ticket) {
    throw new UnsupportedOperationException();
  }
}
