package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/** Token buckets in Valkey via Bucket4j, shared by every task; fails open (P4-T13, D2). */
public class Bucket4jRateLimitAdapter implements RateLimitPort {

  public Bucket4jRateLimitAdapter(
      Supplier<ProxyManager<String>> proxyManagerFactory,
      RateLimitProperties properties,
      String nodeId,
      Clock clock) {}

  @Override
  public Optional<Duration> tryAcquire(RateLimitPolicy policy, String subject) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Duration> tryAcquire(String connectionId, String action, Duration interval) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void forgetConnection(String connectionId) {
    throw new UnsupportedOperationException();
  }
}
