package com.devcool.domain.presence.exception;

import com.devcool.domain.common.DomainException;
import com.devcool.domain.common.ErrorCode;

/** No ids, or more than the pull allows. */
public class InvalidPresenceQueryException extends DomainException {
  public InvalidPresenceQueryException(String message) {
    super(ErrorCode.INVALID_PRESENCE_QUERY, message, null);
  }
}
