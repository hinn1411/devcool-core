package com.devcool.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devcool.support.PostgresTestContainer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Valkey down: the app starts and every health probe stays UP (P4-T05). Port 1 refuses at once. */
@SpringBootTest(
    properties = {
      "spring.data.redis.host=127.0.0.1",
      "spring.data.redis.port=1",
      "devcool.test.context=valkey-down"
    })
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ImportTestcontainers(PostgresTestContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class ValkeyUnavailableIT {

  @Autowired MockMvc mvc;
  @Autowired ValkeyStartupCheck startupCheck;

  // The ALB checks /readiness; env-power and deploy.yml poll /actuator/health.
  @ParameterizedTest
  @ValueSource(
      strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
  void healthStaysUp_whenValkeyIsUnreachable(String path) throws Exception {
    mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
  }

  /**
   * Runs the check itself: the context is shared (TicketValkeyDownIT), so whichever class starts it
   * first gets the startup log.
   */
  @Test
  void startupLogsAWarning_whenValkeyIsUnreachable(CapturedOutput output) {
    assertThatCode(() -> startupCheck.run(null)).doesNotThrowAnyException();
    assertThat(output).contains("Valkey unreachable");
  }
}
