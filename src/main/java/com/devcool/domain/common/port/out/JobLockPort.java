package com.devcool.domain.common.port.out;

import java.time.Duration;
import java.util.Optional;

/**
 * At most one task runs a job at a time, cluster-wide. Saves work only: a paused holder can outlive
 * its lock, so callers must stay correct without it.
 */
public interface JobLockPort {

  /**
   * The holder's token, or empty if another task holds {@code name}. Expires after {@code atMost}.
   */
  Optional<String> tryAcquire(String name, Duration atMost);

  /** Releases only the holder's lock, and not before {@code atLeast} after it was acquired. */
  void release(String name, String token, Duration atLeast);
}
