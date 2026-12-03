package com.devcool.adapters.in.websocket.dto.v2;

/** {@code RESUME}; the channel id is on the envelope. */
public record ResumePayload(Long lastSeq) {}
