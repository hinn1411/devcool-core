package com.devcool.adapters.in.websocket.config;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code /ws} origin allowlist (ADR-0011). Empty fails startup; web apps only (not migrate). */
@ConditionalOnWebApplication
@ConfigurationProperties(prefix = "devcool.ws")
public record WsOriginProps(List<String> allowedOrigins) {

  public WsOriginProps {
    if (allowedOrigins == null || allowedOrigins.isEmpty()) {
      throw new IllegalArgumentException(
          "devcool.ws.allowed-origins must list at least one origin");
    }
    allowedOrigins = List.copyOf(allowedOrigins.stream().map(String::trim).toList());
  }
}
