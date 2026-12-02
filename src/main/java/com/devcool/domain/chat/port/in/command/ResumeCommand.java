package com.devcool.domain.chat.port.in.command;

/** {@code RESUME}: everything after {@code lastSeq} in one channel. */
public record ResumeCommand(Long userId, Long channelId, Long lastSeq) {}
