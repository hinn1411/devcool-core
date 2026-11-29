package com.devcool.adapters.in.websocket.security;

import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.domain.common.ServiceUnavailableException;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The gate for {@code /ws} (ADR-0011): redeems {@code ?ticket=} once and binds its issuer to the
 * session. No bearer-header path: browsers can't send one, and mobile clients don't exist yet.
 */
@Component
@RequiredArgsConstructor
public class AuthHandshakeInterceptor implements HandshakeInterceptor {
  public static final String ATTR_USER_ID = "userId";
  static final String TICKET_PARAM = "ticket";
  private static final Logger log = LoggerFactory.getLogger(AuthHandshakeInterceptor.class);

  private final RedeemTicketUseCase redeemTicket;

  public static Long userIdOf(WebSocketSession session) {
    return (Long) session.getAttributes().get(ATTR_USER_ID);
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    String ticket =
        UriComponentsBuilder.fromUri(request.getURI())
            .build()
            .getQueryParams()
            .getFirst(TICKET_PARAM);
    if (ticket == null || ticket.isBlank()) {
      return reject(response, HttpStatus.UNAUTHORIZED, "missing ticket");
    }

    Optional<Long> userId;
    try {
      userId = redeemTicket.redeem(ticket);
    } catch (ServiceUnavailableException e) {
      return reject(response, HttpStatus.SERVICE_UNAVAILABLE, "ticket store unavailable");
    }
    if (userId.isEmpty()) {
      return reject(response, HttpStatus.UNAUTHORIZED, "unknown, used or expired ticket");
    }

    attributes.put(ATTR_USER_ID, userId.get());
    return true;
  }

  // Returning false alone leaves the default 200: set the status first. Never log the ticket.
  private static boolean reject(ServerHttpResponse response, HttpStatus status, String reason) {
    log.warn("WS handshake rejected ({}): {}", status.value(), reason);
    response.setStatusCode(status);
    return false;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {}
}
