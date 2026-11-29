package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.auth.port.out.TicketPort;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class ValkeyTicketAdapter implements TicketPort {

  @Override
  public void store(String ticket, Long userId, Duration ttl) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Long> take(String ticket) {
    throw new UnsupportedOperationException();
  }
}
