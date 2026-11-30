package com.devcool.domain.auth.port.out;

import java.time.Duration;
import java.util.Optional;

/** Shared across tasks. Throws {@code ServiceUnavailableException} when unreachable. */
public interface TicketPort {
  void store(String ticket, Long userId, Duration ttl);

  /** Atomic read-and-delete: at most one caller wins. */
  Optional<Long> take(String ticket);
}
