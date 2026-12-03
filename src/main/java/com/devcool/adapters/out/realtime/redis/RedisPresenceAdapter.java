package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.presence.port.out.PresencePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** {@code presence:{u}:conns} ZSET of connId → expiry ms (Valkey TIME) + {@code presence:due}. */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisPresenceAdapter implements PresencePort {

  private final StringRedisTemplate redis;

  public RedisPresenceAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public boolean touchConnection(Long userId, String connectionId, Duration ttl) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean removeConnection(Long userId, String connectionId) {
    throw new UnsupportedOperationException();
  }
}
