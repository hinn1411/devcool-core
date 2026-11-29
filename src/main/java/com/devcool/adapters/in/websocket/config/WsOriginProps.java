package com.devcool.adapters.in.websocket.config;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Origins allowed to open {@code /ws} (ADR-0011 §2, CSWSH). Empty fails startup. Web apps only,
 * like {@code WebSocketConfig}: the migrate task has no {@code /ws} and needs no allowlist.
 */
@ConditionalOnWebApplication
@ConfigurationProperties(prefix = "devcool.ws")
public record WsOriginProps(List<String> allowedOrigins) {

  public WsOriginProps {
    if (allowedOrigins == null || allowedOrigins.isEmpty()) {
      throw new IllegalArgumentException(
          "devcool.ws.allowed-origins must list at least one origin");
    }
    allowedOrigins = List.copyOf(allowedOrigins);
  }
}
