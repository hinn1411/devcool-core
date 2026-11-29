package com.devcool.domain.auth.port.in;

import java.util.Optional;

/** Redeems a ticket once: the issuer's userId, or empty if missing, unknown, used or expired. */
public interface RedeemTicketUseCase {
  Optional<Long> redeem(String ticket);
}
