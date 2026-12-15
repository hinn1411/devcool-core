package com.devcool.application.service.chat;

import com.devcool.application.service.RateLimits;
import com.devcool.domain.chat.port.in.PingUseCase;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PingService implements PingUseCase {

  private final RateLimitPort rateLimitPort;

  @Override
  public void ping(String connectionId) {
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.PING, connectionId);
  }
}
