package com.devcool.domain.common.port.out;

import java.time.Duration;
import java.util.Optional;

/** One task per job, cluster-wide. Saves work only: a paused holder can outlive its lock. */
public interface JobLockPort {

  /** The holder's token, or empty if held; expires after {@code atMost}. */
  Optional<String> tryAcquire(String name, Duration atMost);

  /** Only the holder's lock, and not before {@code atLeast} after acquiring. */
  void release(String name, String token, Duration atLeast);
}
