package com.devcool.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devcool.support.PostgresTestContainer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Valkey down at startup (P4-T05): the app still starts and the ALB's readiness probe stays UP, so
 * a Valkey outage can't get tasks replaced. Port 1 refuses connections at once. No Valkey
 * container, so this class gets its own context.
 */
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

  @Test
  void readinessStaysUp_whenValkeyIsUnreachable() throws Exception {
    mvc.perform(get("/actuator/health/readiness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  void startupLogsAWarning_whenValkeyIsUnreachable(CapturedOutput output) {
    assertThat(output).contains("Valkey unreachable");
  }
}
