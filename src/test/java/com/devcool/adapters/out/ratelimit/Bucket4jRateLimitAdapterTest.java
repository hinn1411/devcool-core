package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.devcool.domain.common.RateLimitPolicy;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.BucketProxy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T13: key layout, wait rounding and fail open; the Bucket4j boundary is mocked. */
@ExtendWith(MockitoExtension.class)
class Bucket4jRateLimitAdapterTest {

  private static final RateLimitProperties PROPERTIES =
      new RateLimitProperties(
          "rl:",
          Duration.ofMillis(200),
          Duration.ofSeconds(5),
          Map.of(
              RateLimitPolicy.SEND,
              new RateLimitProperties.Limit(20, 10, Duration.ofSeconds(1)),
              RateLimitPolicy.TYPING_CONNECTION,
              new RateLimitProperties.Limit(1, 1, Duration.ofSeconds(2)),
              RateLimitPolicy.RESUME_CHANNEL,
              new RateLimitProperties.Limit(5, 1, Duration.ofSeconds(2))));

  @Mock private ProxyManager<String> proxyManager;
  @Mock private BucketProxy bucket;

  private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));

  private Bucket4jRateLimitAdapter adapter(Supplier<ProxyManager<String>> factory) {
    return new Bucket4jRateLimitAdapter(factory, PROPERTIES, "node-a", clock);
  }

  /** Done when #1: a user budget is keyed by policy and user id only, so every task shares it. */
  @Test
  void userPolicy_isKeyedByPolicyAndUser_andAllowsWhenConsumed() {
    when(proxyManager.getProxy(eq("rl:SEND:7"), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1)).thenReturn(ConsumptionProbe.consumed(19, 0));

    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
  }

  /** Tomcat connection ids are unique per node only: the node id keeps two nodes' "1" apart. */
  @Test
  void connectionPolicy_keyCarriesTheNodeId() {
    when(proxyManager.getProxy(eq("rl:TYPING_CONNECTION:node-a:conn-1"), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1)).thenReturn(ConsumptionProbe.consumed(0, 0));

    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.TYPING_CONNECTION, "conn-1"))
        .isEmpty();
  }

  @Test
  void userChannelPolicy_isKeyedByTheSubjectAsGiven() {
    when(proxyManager.getProxy(eq("rl:RESUME_CHANNEL:7:42"), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1)).thenReturn(ConsumptionProbe.consumed(4, 0));

    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.RESUME_CHANNEL, "7:42"))
        .isEmpty();
  }

  /** Done when #2: the wait is rounded up, so a client retrying after it is never early. */
  @Test
  void rejected_returnsTheRefillWait_roundedUpToTheMillisecond() {
    when(proxyManager.getProxy(eq("rl:SEND:7"), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1))
        .thenReturn(ConsumptionProbe.rejected(0, 99_000_001L, 2_000_000_000L));

    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.SEND, "7"))
        .contains(Duration.ofMillis(100));
  }

  /** Done when #7 (D2): Valkey errors or timeouts allow the action. */
  @Test
  void valkeyFailure_allowsTheAction() {
    when(proxyManager.getProxy(anyString(), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1))
        .thenThrow(new IllegalStateException("Valkey timed out"));

    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
  }

  /** Done when #7: startup never needs Valkey; a failed connect allows and backs off. */
  @Test
  void failedConnect_allows_andIsNotRetriedUntilTheBackoffHasPassed() {
    AtomicInteger attempts = new AtomicInteger();
    Supplier<ProxyManager<String>> failing =
        () -> {
          attempts.incrementAndGet();
          throw new IllegalStateException("connection refused");
        };
    Bucket4jRateLimitAdapter adapter = adapter(failing);

    assertThat(adapter.tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
    clock.advance(Duration.ofSeconds(4));
    assertThat(adapter.tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
    assertThat(attempts).hasValue(1);

    clock.advance(Duration.ofSeconds(2));
    assertThat(adapter.tryAcquire(RateLimitPolicy.SEND, "7")).isEmpty();
    assertThat(attempts).hasValue(2);
  }

  /** The connection is opened lazily, once: not in the constructor, not per call. */
  @Test
  void connectsOnFirstUse_once() {
    AtomicInteger attempts = new AtomicInteger();
    Supplier<ProxyManager<String>> counting =
        () -> {
          attempts.incrementAndGet();
          return proxyManager;
        };
    when(proxyManager.getProxy(eq("rl:SEND:7"), any())).thenReturn(bucket);
    when(bucket.tryConsumeAndReturnRemaining(1)).thenReturn(ConsumptionProbe.consumed(19, 0));

    Bucket4jRateLimitAdapter adapter = adapter(counting);
    assertThat(attempts).hasValue(0);

    adapter.tryAcquire(RateLimitPolicy.SEND, "7");
    adapter.tryAcquire(RateLimitPolicy.SEND, "7");

    assertThat(attempts).hasValue(1);
  }

  /** A policy missing from the configuration is a wiring bug: allow, don't break the frame. */
  @Test
  void unconfiguredPolicy_allowsWithoutTouchingValkey() {
    assertThat(adapter(() -> proxyManager).tryAcquire(RateLimitPolicy.TICKET, "7")).isEmpty();
    verify(proxyManager, never()).getProxy(anyString(), any());
  }

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration by) {
      now = now.plus(by);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
