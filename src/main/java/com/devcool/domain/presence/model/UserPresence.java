package com.devcool.domain.presence.model;

import java.time.Instant;

/** {@code lastSeenAt} is null until the first offline. */
public record UserPresence(Long userId, boolean online, Instant lastSeenAt) {}
