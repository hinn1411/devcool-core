package com.devcool.domain.chat.port.in.command;

/** Only {@code channelId} comes from the frame; the rest is the server's session state. */
public record TypingCommand(String connectionId, Long channelId, Long userId) {}
