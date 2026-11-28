package com.devcool.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * One PING at startup so the log says whether Valkey is reachable (P4-T05). Never fails startup:
 * Valkey stays out of the probes, so an outage can't block a deploy.
 */
public class ValkeyStartupCheck implements ApplicationRunner {

  private final RedisConnectionFactory connectionFactory;

  public ValkeyStartupCheck(RedisConnectionFactory connectionFactory) {
    this.connectionFactory = connectionFactory;
  }

  @Override
  public void run(ApplicationArguments args) {
    throw new UnsupportedOperationException();
  }
}
