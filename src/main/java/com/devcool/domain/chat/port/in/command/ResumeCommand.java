package com.devcool.domain.chat.port.in.command;

public record ResumeCommand(Long userId, Long channelId, Long lastSeq) {}
