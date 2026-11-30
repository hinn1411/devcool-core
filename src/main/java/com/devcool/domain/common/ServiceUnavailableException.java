package com.devcool.domain.common;

import java.util.Map;

/** Backing store unreachable; retryable (503). */
public class ServiceUnavailableException extends DomainException {
  public ServiceUnavailableException(String message) {
    super(ErrorCode.SERVICE_UNAVAILABLE, message, Map.of());
  }

  public ServiceUnavailableException(String message, Throwable cause) {
    this(message);
    initCause(cause);
  }
}
