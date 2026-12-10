package com.devcool.adapters.in.web.util;

import com.devcool.domain.common.ErrorCode;
import org.springframework.http.HttpStatus;

public class HttpErrorMapper {
  private HttpErrorMapper() {}

  public static HttpStatus toHttpStatus(ErrorCode code) {
    return switch (code) {
      case USER_NOT_FOUND, CHANNEL_NOT_FOUND, MESSAGE_NOT_FOUND -> HttpStatus.NOT_FOUND;
      case EMAIL_ALREADY_USED,
              USERNAME_ALREADY_USED,
              DUPLICATE_MEMBER,
              CLIENT_MSG_ID_REUSED,
              MESSAGE_VERSION_CONFLICT,
              REACTION_LIMIT_REACHED ->
          HttpStatus.CONFLICT;
      case PASSWORD_WEAK,
              PASSWORD_INCORRECT,
              PASSWORD_NOT_MATCH,
              PASSWORD_DUPLICATE,
              USER_DUPLICATE,
              VALIDATION_ERROR ->
          HttpStatus.UNPROCESSABLE_ENTITY;
      case INVALID_CHANNEL_CONFIG,
              INVALID_MEDIA_CONTENT,
              INVALID_MESSAGE_CONFIG,
              INVALID_CLIENT_MSG_ID,
              INVALID_HISTORY_CURSOR,
              INVALID_CHANNEL_CURSOR,
              INVALID_EMOJI,
              INVALID_SEARCH_QUERY,
              INVALID_PRESENCE_QUERY,
              INVALID_REQUEST,
              INVALID_OBJECT_KEY ->
          HttpStatus.BAD_REQUEST;
      case REFRESH_TOKEN_INVALID, INVALID_CREDENTIALS, UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
      case MEMBER_NOT_FOUND, FORBIDDEN, MESSAGE_EDIT_WINDOW_CLOSED -> HttpStatus.FORBIDDEN;
      case UNSUPPORTED_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
      case TOO_LARGE_MEDIA -> HttpStatus.PAYLOAD_TOO_LARGE;
      case OK -> HttpStatus.OK;
      case CREATED -> HttpStatus.CREATED;
      case INTERNAL_SERVER_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
      case SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
      case RATE_LIMITED -> throw new UnsupportedOperationException();
    };
  }
}
