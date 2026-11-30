package com.devcool.adapters.in.web.controller;

import com.devcool.adapters.in.web.dto.response.TicketResponse;
import com.devcool.adapters.in.web.dto.wrapper.ApiErrorResponse;
import com.devcool.adapters.in.web.dto.wrapper.ApiSuccessResponse;
import com.devcool.adapters.in.web.util.ApiResponseFactory;
import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.in.IssueTicketUseCase;
import com.devcool.domain.common.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "WebSocket")
@RestController
@RequestMapping("/api/v1/ws")
@RequiredArgsConstructor
public class TicketController {

  private final IssueTicketUseCase issueTicket;

  @Operation(
      summary = "Get a WebSocket ticket",
      description = "One-time ticket for `/ws?ticket=`: single use, expires after `expiresIn` s",
      security = {@SecurityRequirement(name = "bearerAuth")},
      responses = {
        @ApiResponse(responseCode = "200", description = "OK"),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized",
            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
            responseCode = "503",
            description = "Ticket store unavailable; retry",
            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
      })
  @PostMapping("/ticket")
  public ResponseEntity<ApiSuccessResponse<TicketResponse>> issue(Authentication auth) {
    Ticket ticket = issueTicket.issue(Long.valueOf(auth.getName()));
    TicketResponse response = new TicketResponse(ticket.value(), ticket.ttl().toSeconds());
    return ResponseEntity.ok(
        ApiResponseFactory.success(HttpStatus.OK, ErrorCode.OK.code(), "Ticket issued", response));
  }
}
