package com.devcool.adapters.in.websocket.dto.v2;

import com.devcool.domain.chat.model.PresenceEvent;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/** {@code PRESENCE}: {@code {userId, status: online|offline, lastSeen?}}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PresencePayload(Long userId, String status, Instant lastSeen) {

  public static PresencePayload from(PresenceEvent event) {
    return new PresencePayload(
        event.userId(), event.online() ? "online" : "offline", event.lastSeen());
  }
}
