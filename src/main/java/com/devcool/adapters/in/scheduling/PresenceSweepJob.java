package com.devcool.adapters.in.scheduling;

import com.devcool.domain.presence.port.in.PresenceSweepUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the presence sweep every 15 s (P4-T11). Every api task schedules it and a job lock lets one
 * run; P6-T04 moves it to {@code worker}. The property is the ADR-0001 guard until then.
 */
@Component
@Profile("!migrate")
@ConditionalOnProperty(
    name = "devcool.presence.sweeper.enabled",
    havingValue = "true",
    matchIfMissing = true)
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class PresenceSweepJob {

  private final PresenceSweepUseCase sweep;

  public PresenceSweepJob(PresenceSweepUseCase sweep) {
    this.sweep = sweep;
  }

  @Scheduled(fixedDelay = 15, initialDelay = 15, timeUnit = TimeUnit.SECONDS)
  public void run() {
    sweep.sweep();
  }
}
