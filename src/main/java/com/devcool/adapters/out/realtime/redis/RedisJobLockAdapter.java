package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.common.port.out.JobLockPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * {@code SET NX PX} lock with a per-run token (P4-T11): expires if the holder dies, released only
 * by its holder, held at least {@code atLeast} so a fast run still blocks the interval.
 */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class RedisJobLockAdapter implements JobLockPort {

  private static final RedisScript<Long> ACQUIRE =
      RedisScript.of(new ClassPathResource("redis/job-lock-acquire.lua"), Long.class);

  private static final RedisScript<Long> RELEASE =
      RedisScript.of(new ClassPathResource("redis/job-lock-release.lua"), Long.class);

  private final StringRedisTemplate redis;

  public RedisJobLockAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public Optional<String> tryAcquire(String name, Duration atMost) {
    String token = UUID.randomUUID().toString();
    Long taken = run(ACQUIRE, name, token, atMost);
    return Long.valueOf(1).equals(taken) ? Optional.of(token) : Optional.empty();
  }

  @Override
  public void release(String name, String token, Duration atLeast) {
    run(RELEASE, name, token, atLeast);
  }

  private Long run(RedisScript<Long> script, String name, String token, Duration duration) {
    try {
      return redis.execute(
          script, List.of("lock:" + name), token, String.valueOf(duration.toMillis()));
    } catch (DataAccessException e) {
      throw new ServiceUnavailableException("Job lock store unavailable", e);
    }
  }
}
