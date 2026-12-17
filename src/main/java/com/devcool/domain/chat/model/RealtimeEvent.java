package com.devcool.domain.chat.model;

/** A push to every live subscriber of {@link #channelId()}. */
public sealed interface RealtimeEvent
    permits MessageEvent,
        MessageUpdatedEvent,
        MessageDeletedEvent,
        ReactionEvent,
        ReadReceiptEvent,
        PresenceEvent,
        TypingEvent {
  Long channelId();

  /** Safe to drop when a lane is busy: the next one replaces it. */
  default boolean ephemeral() {
    return isEphemeralType(getClass());
  }

  /** TYPING and PRESENCE only; null (unknown type) is not. */
  static boolean isEphemeralType(Class<?> type) {
    return type != null && (type == TypingEvent.class || type == PresenceEvent.class);
  }
}
