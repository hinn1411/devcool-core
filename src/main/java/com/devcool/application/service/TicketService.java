package com.devcool.application.service;

import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.in.IssueTicketUseCase;
import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.domain.auth.port.out.TicketPort;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** One-time WebSocket tickets (ADR-0011): 32 random bytes, base64url, single use, 30 s. */
@Service
@RequiredArgsConstructor
public class TicketService implements IssueTicketUseCase, RedeemTicketUseCase {

  private static final int TICKET_BYTES = 32;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

  private final TicketPort ticketPort;

  @Override
  public Ticket issue(Long userId) {
    byte[] bytes = new byte[TICKET_BYTES];
    RANDOM.nextBytes(bytes);
    String value = BASE64URL.encodeToString(bytes);
    ticketPort.store(value, userId, Ticket.TTL);
    return new Ticket(value, Ticket.TTL);
  }

  @Override
  public Optional<Long> redeem(String ticket) {
    if (ticket == null || ticket.isBlank()) {
      return Optional.empty();
    }
    return ticketPort.take(ticket);
  }
}
