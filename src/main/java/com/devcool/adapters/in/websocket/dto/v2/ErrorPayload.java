package com.devcool.adapters.in.websocket.dto.v2;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Payload of {@code NACK} and {@code ERROR}; {@code retryAfterMs} only for RATE_LIMITED. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorPayload(NackCode code, String message, Long retryAfterMs) {

  public ErrorPayload(NackCode code, String message) {
    this(code, message, null);
  }
}
