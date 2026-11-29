package com.devcool.config;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

/** Logs whether Valkey answers a PING at startup; never fails startup (P4-T05). */
@Component
@Profile("!migrate")
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the connection factory; a shared bean, not owned state")
public class ValkeyStartupCheck implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(ValkeyStartupCheck.class);

  private final RedisConnectionFactory connectionFactory;

  public ValkeyStartupCheck(RedisConnectionFactory connectionFactory) {
    this.connectionFactory = connectionFactory;
  }

  @Override
  public void run(ApplicationArguments args) {
    try (RedisConnection connection = connectionFactory.getConnection()) {
      connection.ping();
      log.info("Valkey reachable");
    } catch (RuntimeException e) {
      log.warn(
          "Valkey unreachable at startup ({}): {} ({})",
          target(),
          e.getMessage(),
          NestedExceptionUtils.getMostSpecificCause(e).getMessage());
    }
  }

  private String target() {
    return connectionFactory instanceof LettuceConnectionFactory lettuce
        ? lettuce.getHostName() + ":" + lettuce.getPort()
        : "unknown endpoint";
  }
}
