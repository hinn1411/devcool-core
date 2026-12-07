package com.devcool.adapters.out.realtime.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcool.domain.common.port.out.JobLockPort;
import com.devcool.support.AbstractIntegrationTest;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** P4-T11 Done when #7: lock cases 1–3 (crashed holder, wrong-token release, hold at least). */
class RedisJobLockAdapterIT extends AbstractIntegrationTest {

  private static final Duration AT_MOST = Duration.ofSeconds(60);

  @Autowired JobLockPort locks;

  /** The shared container may be reused across runs: a fresh name per test. */
  private final String name = "test-job-" + UUID.randomUUID();

  @Test
  void secondTakerIsRefusedWhileHeld() {
    assertThat(locks.tryAcquire(name, AT_MOST)).isPresent();

    assertThat(locks.tryAcquire(name, AT_MOST)).isEmpty();
  }

  @Test
  void lockOfACrashedHolderExpiresAfterAtMost() {
    assertThat(locks.tryAcquire(name, Duration.ofMillis(300))).isPresent();

    await().atMost(Duration.ofSeconds(5)).until(() -> locks.tryAcquire(name, AT_MOST).isPresent());
  }

  @Test
  void releaseWithAnotherTokenKeepsTheLock() {
    assertThat(locks.tryAcquire(name, AT_MOST)).isPresent();

    locks.release(name, "not-mine", Duration.ZERO);

    assertThat(locks.tryAcquire(name, AT_MOST)).as("still held by the first taker").isEmpty();
  }

  @Test
  void releaseKeepsTheLockUntilAtLeastHasPassed() {
    String token = locks.tryAcquire(name, AT_MOST).orElseThrow();

    locks.release(name, token, Duration.ofSeconds(10));

    assertThat(locks.tryAcquire(name, AT_MOST))
        .as("a fast run still blocks the interval")
        .isEmpty();
  }

  @Test
  void releaseAfterAtLeastFreesTheLock() {
    String token = locks.tryAcquire(name, AT_MOST).orElseThrow();

    locks.release(name, token, Duration.ZERO);

    assertThat(locks.tryAcquire(name, AT_MOST)).isPresent();
  }

  @Test
  void eachAcquireGetsItsOwnToken() {
    Optional<String> first = locks.tryAcquire(name, AT_MOST);
    locks.release(name, first.orElseThrow(), Duration.ZERO);

    Optional<String> second = locks.tryAcquire(name, AT_MOST);

    assertThat(second).isPresent().isNotEqualTo(first);
  }
}
