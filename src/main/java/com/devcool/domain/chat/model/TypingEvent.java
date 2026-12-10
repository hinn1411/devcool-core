package com.devcool.domain.chat.model;

/** {@code TYPING}: never stored; clients expire it after 5 s (03 §8). */
public record TypingEvent(Long channelId, Long userId) implements RealtimeEvent {}
