package com.devcool.application.service;

import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.in.IssueTicketUseCase;
import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.domain.auth.port.out.TicketPort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.model.enums.UserStatus;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** One-time WS tickets (ADR-0011): 32 random bytes, base64url, single use. */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected port beans")
public class TicketService implements IssueTicketUseCase, RedeemTicketUseCase {

  private static final int TICKET_BYTES = 32;

  /** Per user, on every node (P4-T13 D3). */
  static final int MAX_LIVE_CONNECTIONS = 10;

  /** A crashed tab's connection expires within the presence TTL (60 s), freeing a slot. */
  static final Duration CAP_RETRY_AFTER = Duration.ofSeconds(60);

  private static final Pattern TICKET_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

  private final TicketPort ticketPort;
  private final UserPort userPort;
  private final PresencePort presencePort;
  private final RateLimitPort rateLimitPort;

  @Override
  public Ticket issue(Long userId) {
    // Budget first: it's one Valkey call, and it bounds tickets minted ahead of connecting.
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.TICKET, userId);
    if (presencePort.countLive(userId) >= MAX_LIVE_CONNECTIONS) {
      throw new RateLimitedException(CAP_RETRY_AFTER);
    }
    byte[] bytes = new byte[TICKET_BYTES];
    RANDOM.nextBytes(bytes);
    String value = BASE64URL.encodeToString(bytes);
    ticketPort.store(value, userId, Ticket.TTL);
    return new Ticket(value, Ticket.TTL);
  }

  /** Malformed tickets never reach the store; inactive users are rejected. */
  @Override
  public Optional<Long> redeem(String ticket) {
    if (ticket == null || !TICKET_FORMAT.matcher(ticket).matches()) {
      return Optional.empty();
    }
    return ticketPort.take(ticket).filter(this::isActive);
  }

  private boolean isActive(Long userId) {
    return userPort.findById(userId).filter(u -> u.getStatus() == UserStatus.ACTIVE).isPresent();
  }
}
