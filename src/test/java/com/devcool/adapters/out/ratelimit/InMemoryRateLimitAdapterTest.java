package com.devcool.adapters.out.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** P4-T12 Done when #2, #6: one use per interval per (connection, action). */
class InMemoryRateLimitAdapterTest {

  private static final Duration TWO_SECONDS = Duration.ofSeconds(2);

  private final MovableClock clock = new MovableClock(Instant.parse("2026-12-10T10:00:00Z"));
  private final InMemoryRateLimitAdapter limiter = new InMemoryRateLimitAdapter(clock);

  @Test
  void firstUse_isAllowed() {
    assertThat(limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS)).isEmpty();
  }

  @Test
  void secondUseWithinTheInterval_returnsTheRemainingWait() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);
    clock.advance(Duration.ofMillis(500));

    assertThat(limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS)).contains(Duration.ofMillis(1500));
  }

  @Test
  void useAfterTheInterval_isAllowedAgain() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);
    clock.advance(TWO_SECONDS);

    assertThat(limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS)).isEmpty();
  }

  /** A held key must not push the next allowed frame further out. */
  @Test
  void throttledUse_doesNotExtendTheWindow() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);
    clock.advance(Duration.ofSeconds(1));
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);
    clock.advance(Duration.ofSeconds(1));

    assertThat(limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS)).isEmpty();
  }

  /** Another tab of the same user has its own budget. */
  @Test
  void eachConnectionHasItsOwnBudget() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);

    assertThat(limiter.tryAcquire("c-2", "TYPING", TWO_SECONDS)).isEmpty();
  }

  @Test
  void eachActionHasItsOwnBudget() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);

    assertThat(limiter.tryAcquire("c-1", "OTHER", TWO_SECONDS)).isEmpty();
  }

  @Test
  void forgetConnection_dropsItsBudgets_andLeavesOthers() {
    limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS);
    limiter.tryAcquire("c-2", "TYPING", TWO_SECONDS);

    limiter.forgetConnection("c-1");

    assertThat(limiter.tryAcquire("c-1", "TYPING", TWO_SECONDS)).isEmpty();
    assertThat(limiter.tryAcquire("c-2", "TYPING", TWO_SECONDS)).isPresent();
  }

  @Test
  void forgetConnection_unknown_isANoOp() {
    limiter.forgetConnection("never-seen");

    assertThat(limiter.tryAcquire("never-seen", "TYPING", TWO_SECONDS)).isEmpty();
  }

  private static final class MovableClock extends Clock {
    private Instant now;

    MovableClock(Instant now) {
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
