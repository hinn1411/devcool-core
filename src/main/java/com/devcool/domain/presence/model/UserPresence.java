package com.devcool.domain.presence.model;

import java.time.Instant;

/** One user's presence for a pull; {@code lastSeenAt} is null until their first offline. */
public record UserPresence(Long userId, boolean online, Instant lastSeenAt) {}
