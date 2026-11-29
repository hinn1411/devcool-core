package com.devcool.domain.auth.port.in;

import com.devcool.domain.auth.model.Ticket;

/** Issues a one-time WebSocket ticket for an authenticated user (ADR-0011). */
public interface IssueTicketUseCase {
  Ticket issue(Long userId);
}
