package com.devcool.adapters.out.ratelimit;

import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Bucket4j token buckets in Valkey, shared by every task. Fails open: Valkey down = allowed. */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the shared Clock; not owned state")
public class Bucket4jRateLimitAdapter implements RateLimitPort {

  private static final Logger log = LoggerFactory.getLogger(Bucket4jRateLimitAdapter.class);

  private static final long WARN_EVERY_MS = 10_000;
  private static final long NANOS_PER_MILLI = 1_000_000;

  private final Supplier<ProxyManager<String>> proxyManagerFactory;
  private final Map<RateLimitPolicy, BucketConfiguration> buckets =
      new EnumMap<>(RateLimitPolicy.class);
  private final String keyPrefix;
  private final Duration reconnectBackoff;
  private final String nodeId;
  private final Clock clock;

  /** One thread connects; the others allow instead of waiting. */
  private final ReentrantLock connecting = new ReentrantLock();

  private final AtomicReference<ProxyManager<String>> proxyManager = new AtomicReference<>();
  private volatile long nextConnectAtMs;
  private final AtomicLong lastWarnAtMs = new AtomicLong(Long.MIN_VALUE / 2);

  public Bucket4jRateLimitAdapter(
      Supplier<ProxyManager<String>> proxyManagerFactory,
      RateLimitProperties properties,
      String nodeId,
      Clock clock) {
    this.proxyManagerFactory = proxyManagerFactory;
    this.keyPrefix = properties.keyPrefix();
    this.reconnectBackoff = properties.reconnectBackoff();
    this.nodeId = nodeId;
    this.clock = clock;
    properties.limits().forEach((policy, limit) -> buckets.put(policy, toBucket(limit)));
  }

  @Override
  public Optional<Duration> tryAcquire(RateLimitPolicy policy, String subject) {
    BucketConfiguration bucket = buckets.get(policy);
    ProxyManager<String> manager = connectedOrNull();
    if (manager == null) {
      return Optional.empty();
    }
    try {
      ConsumptionProbe probe =
          manager.getProxy(key(policy, subject), () -> bucket).tryConsumeAndReturnRemaining(1);
      if (probe.isConsumed()) {
        return Optional.empty();
      }
      // Rounded up, so a retry after this wait is never early.
      long waitMs = Math.ceilDiv(probe.getNanosToWaitForRefill(), NANOS_PER_MILLI);
      return Optional.of(Duration.ofMillis(waitMs));
    } catch (RuntimeException e) {
      warnAtMostEvery10s(policy.name(), e);
      return Optional.empty();
    }
  }

  /** Connection ids repeat across nodes, so their keys carry the node id. */
  private String key(RateLimitPolicy policy, String subject) {
    String scope = policy.scope() == RateLimitPolicy.Scope.CONNECTION ? nodeId + ":" : "";
    return keyPrefix + policy.name() + ":" + scope + subject;
  }

  /** Lazy, so startup never needs Valkey; a failed connect waits out the backoff. */
  private ProxyManager<String> connectedOrNull() {
    ProxyManager<String> current = proxyManager.get();
    if (current != null || clock.millis() < nextConnectAtMs || !connecting.tryLock()) {
      return current;
    }
    try {
      if (proxyManager.get() == null && clock.millis() >= nextConnectAtMs) {
        proxyManager.set(proxyManagerFactory.get());
      }
      return proxyManager.get();
    } catch (RuntimeException e) {
      nextConnectAtMs = clock.millis() + reconnectBackoff.toMillis();
      warnAtMostEvery10s("connect", e);
      return null;
    } finally {
      connecting.unlock();
    }
  }

  /** An outage hits every frame: one line per 10 s. */
  private void warnAtMostEvery10s(String step, RuntimeException e) {
    long now = clock.millis();
    long last = lastWarnAtMs.get();
    if (now - last >= WARN_EVERY_MS && lastWarnAtMs.compareAndSet(last, now)) {
      log.warn("Rate limiter can't reach Valkey ({}): allowed: {}", step, e.toString());
    }
  }

  private static BucketConfiguration toBucket(RateLimitProperties.Limit limit) {
    return BucketConfiguration.builder()
        .addLimit(
            bandwidth ->
                bandwidth
                    .capacity(limit.capacity())
                    .refillGreedy(limit.refillTokens(), limit.refillPeriod()))
        .build();
  }
}
