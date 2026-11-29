package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.auth.port.out.TicketPort;
import com.devcool.domain.common.ServiceUnavailableException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** {@code ws:ticket:{t} → userId} with a TTL; redeemed with {@code GETDEL} (ADR-0011 §1). */
@Component
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the template; a shared bean, not owned state")
public class ValkeyTicketAdapter implements TicketPort {

  static final String KEY_PREFIX = "ws:ticket:";

  private final StringRedisTemplate redis;

  public ValkeyTicketAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public void store(String ticket, Long userId, Duration ttl) {
    try {
      redis.opsForValue().set(KEY_PREFIX + ticket, String.valueOf(userId), ttl);
    } catch (DataAccessException e) {
      throw unavailable(e);
    }
  }

  @Override
  public Optional<Long> take(String ticket) {
    try {
      return Optional.ofNullable(redis.opsForValue().getAndDelete(KEY_PREFIX + ticket))
          .map(Long::valueOf);
    } catch (DataAccessException e) {
      throw unavailable(e);
    }
  }

  // The message never carries the ticket: it would end up in logs.
  private static ServiceUnavailableException unavailable(DataAccessException cause) {
    ServiceUnavailableException e = new ServiceUnavailableException("Ticket store unavailable");
    e.initCause(cause);
    return e;
  }
}
