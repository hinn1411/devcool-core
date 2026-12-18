package com.devcool.adapters.in.websocket.session;

import org.springframework.web.socket.CloseStatus;

/** Server-initiated close codes (ADR-0005 rule 2). */
public final class CloseCodes {

  /** The user's 11th live socket; the client doesn't auto-reconnect. */
  public static final CloseStatus TOO_MANY_CONNECTIONS =
      CloseStatus.POLICY_VIOLATION.withReason("Too many connections");

  /** No PING for the live TTL; the client reconnects, as after an idle close. */
  public static final CloseStatus HEARTBEAT_MISSED =
      CloseStatus.GOING_AWAY.withReason("Heartbeat missed");

  private CloseCodes() {}
}
