package com.devcool.domain.common;

import java.util.Map;

/** A backing store is unreachable; the caller may retry (503). */
public class ServiceUnavailableException extends DomainException {
  public ServiceUnavailableException(String message) {
    super(ErrorCode.SERVICE_UNAVAILABLE, message, Map.of());
  }
}
