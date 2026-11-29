package com.devcool.adapters.in.websocket.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Origins allowed to open {@code /ws} (ADR-0011 §2, CSWSH). */
@ConfigurationProperties(prefix = "devcool.ws")
public record WsOriginProps(List<String> allowedOrigins) {}
