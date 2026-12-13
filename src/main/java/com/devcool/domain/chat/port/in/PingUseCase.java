package com.devcool.domain.chat.port.in;

/** {@code PING} budget per connection (P4-T13); throws {@code RateLimitedException} when over. */
public interface PingUseCase {

  void ping(Long userId, String connectionId);
}
