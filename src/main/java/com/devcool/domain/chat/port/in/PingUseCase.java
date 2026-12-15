package com.devcool.domain.chat.port.in;

/** {@code PING} budget per connection; throws {@code RateLimitedException} when over. */
public interface PingUseCase {

  void ping(String connectionId);
}
