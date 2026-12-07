package com.devcool.domain.presence.model;

/** A user in {@code presence:due} whose check time (Valkey ms) has passed. */
public record DueUser(Long userId, long dueAtMillis) {}
