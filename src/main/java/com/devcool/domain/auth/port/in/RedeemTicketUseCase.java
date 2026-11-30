package com.devcool.domain.auth.port.in;

import java.util.Optional;

/** The issuer's userId once; empty if invalid, used, expired or the user is inactive. */
public interface RedeemTicketUseCase {
  Optional<Long> redeem(String ticket);
}
