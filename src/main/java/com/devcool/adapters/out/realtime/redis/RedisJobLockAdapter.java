package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.common.port.out.JobLockPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** {@code SET NX PX} lock with a per-run token (P4-T11). */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisJobLockAdapter implements JobLockPort {

  private final StringRedisTemplate redis;

  public RedisJobLockAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public Optional<String> tryAcquire(String name, Duration atMost) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void release(String name, String token, Duration atLeast) {
    throw new UnsupportedOperationException();
  }
}
