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

  /** Lossy and cheap to lose: shed first when a delivery lane is busy. */
  default boolean ephemeral() {
    return ephemeral(getClass());
  }

  /** TYPING and PRESENCE: the next one, or a pull, replaces a lost one. */
  static boolean ephemeral(Class<?> type) {
    return type == TypingEvent.class || type == PresenceEvent.class;
  }
}
