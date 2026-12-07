package com.devcool.adapters.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.devcool.domain.presence.port.in.PresenceSweepUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** P4-T11 Done when #7: the sweep never runs under {@code migrate} and can be switched off. */
class PresenceSweepJobTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(PresenceSweepJob.class)
          .withBean(PresenceSweepUseCase.class, () -> () -> {});

  @Test
  void registeredByDefault() {
    runner.run(ctx -> assertThat(ctx).hasSingleBean(PresenceSweepJob.class));
  }

  @Test
  void notRegisteredUnderTheMigrateProfile() {
    runner
        .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("migrate"))
        .run(ctx -> assertThat(ctx).doesNotHaveBean(PresenceSweepJob.class));
  }

  @Test
  void notRegisteredWhenSwitchedOff() {
    runner
        .withPropertyValues("devcool.presence.sweeper.enabled=false")
        .run(ctx -> assertThat(ctx).doesNotHaveBean(PresenceSweepJob.class));
  }

  @Test
  void runDelegatesToTheSweep() {
    PresenceSweepUseCase sweep = mock(PresenceSweepUseCase.class);

    new PresenceSweepJob(sweep).run();

    verify(sweep).sweep();
  }
}
