package com.devcool.domain.auth.port.out;

import java.time.Duration;
import java.util.Optional;

/**
 * Shared ticket store, so any task can redeem a ticket another task issued. Both methods throw
 * {@code ServiceUnavailableException} when the store is unreachable.
 */
public interface TicketPort {
  void store(String ticket, Long userId, Duration ttl);

  /** Atomic read-and-delete: at most one caller gets the userId. */
  Optional<Long> take(String ticket);
}
