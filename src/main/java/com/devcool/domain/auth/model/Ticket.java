package com.devcool.domain.auth.model;

import java.time.Duration;

/** One-time WS handshake ticket (ADR-0011). */
public record Ticket(String value, Duration ttl) {

  public static final Duration TTL = Duration.ofSeconds(30);
}
