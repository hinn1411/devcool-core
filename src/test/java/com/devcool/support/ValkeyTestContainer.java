package com.devcool.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** One Valkey container for all full-context ITs (P4-T05). May be reused: use unique keys. */
public interface ValkeyTestContainer {

  /** {@code valkey/valkey:8-alpine} (same major as ElastiCache) by digest; bump with imagetools. */
  DockerImageName VALKEY_IMAGE =
      DockerImageName.parse(
          "valkey/valkey@sha256:9971099af41c36e887aabdfe22b80c0fe45df949163dfc9cb434febc57cfc3fc");

  int PORT = 6379;

  /** GenericContainer gives Boot no image hint. */
  @ServiceConnection(name = "redis")
  GenericContainer<?> VALKEY = startedValkey();

  private static GenericContainer<?> startedValkey() {
    GenericContainer<?> valkey =
        new GenericContainer<>(VALKEY_IMAGE).withExposedPorts(PORT).withReuse(true);
    valkey.start();
    return valkey;
  }
}
