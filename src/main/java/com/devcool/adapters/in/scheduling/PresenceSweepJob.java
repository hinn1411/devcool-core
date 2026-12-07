package com.devcool.adapters.in.scheduling;

import com.devcool.domain.presence.port.in.PresenceSweepUseCase;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.stereotype.Component;

/** Runs the presence sweep on a schedule (P4-T11). */
@Component
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected shared bean")
public class PresenceSweepJob {

  private final PresenceSweepUseCase sweep;

  public PresenceSweepJob(PresenceSweepUseCase sweep) {
    this.sweep = sweep;
  }

  public void run() {
    throw new UnsupportedOperationException();
  }
}
