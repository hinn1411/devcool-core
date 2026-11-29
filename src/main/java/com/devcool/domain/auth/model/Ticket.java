package com.devcool.domain.auth.model;

import java.time.Duration;

/** One-time WebSocket handshake ticket (ADR-0011): single use, expires after {@link #TTL}. */
public record Ticket(String value, Duration ttl) {

  public static final Duration TTL = Duration.ofSeconds(30);
}
