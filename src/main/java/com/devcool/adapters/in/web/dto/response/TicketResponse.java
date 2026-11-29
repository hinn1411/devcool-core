package com.devcool.adapters.in.web.dto.response;

/** {@code expiresIn} is in seconds (ADR-0011 §1). */
public record TicketResponse(String ticket, long expiresIn) {}
