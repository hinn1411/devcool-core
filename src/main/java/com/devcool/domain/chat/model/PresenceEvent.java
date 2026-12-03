package com.devcool.domain.chat.model;

import java.time.Instant;

/** {@code PRESENCE} in one channel the user shares (≤ 50 members, 03 §7). */
public record PresenceEvent(Long channelId, Long userId, boolean online, Instant lastSeen)
    implements RealtimeEvent {

  public static PresenceEvent online(Long channelId, Long userId) {
    return new PresenceEvent(channelId, userId, true, null);
  }

  public static PresenceEvent offline(Long channelId, Long userId, Instant lastSeen) {
    return new PresenceEvent(channelId, userId, false, lastSeen);
  }
}
