package com.devcool.adapters.in.web.controller;

import com.devcool.adapters.in.web.dto.mapper.PresenceDtoMapper;
import com.devcool.adapters.in.web.dto.response.PresenceResponse;
import com.devcool.adapters.in.web.dto.wrapper.ApiSuccessResponse;
import com.devcool.adapters.in.web.util.ApiResponseFactory;
import com.devcool.domain.common.ErrorCode;
import com.devcool.domain.presence.port.in.GetPresenceQuery;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/presence")
@RequiredArgsConstructor
public class PresenceController {
  private final GetPresenceQuery presenceQuery;
  private final PresenceDtoMapper mapper;

  @Operation(
      summary = "Presence of up to 100 users",
      description = "Only users sharing a channel with you are returned; others are omitted.")
  @GetMapping
  ResponseEntity<ApiSuccessResponse<List<PresenceResponse>>> getPresence(
      @RequestParam(required = false) List<Long> userIds, Authentication auth) {
    List<PresenceResponse> dto =
        mapper.toResponses(presenceQuery.byUserIds(Long.valueOf(auth.getName()), userIds));
    return ResponseEntity.ok(
        ApiResponseFactory.success(HttpStatus.OK, ErrorCode.OK.code(), "Presence", dto));
  }
}
