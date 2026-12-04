package com.devcool.adapters.in.web.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(name = "PresenceResponse", description = "Presence of a user who shares a channel with you")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PresenceResponse(
    @Schema(example = "101") String userId,
    boolean online,
    @Schema(description = "When their last connection closed; absent if never")
        Instant lastSeenAt) {}
