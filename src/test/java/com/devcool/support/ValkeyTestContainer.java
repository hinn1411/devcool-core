package com.devcool.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One Valkey container shared by all full-context ITs, started once per JVM (ADR-0006, P4-T05).
 * Reused across runs only if enabled in {@code ~/.testcontainers.properties}, so don't assume an
 * empty keyspace: use unique keys.
 */
public interface ValkeyTestContainer {

  /**
   * {@code valkey/valkey:8-alpine}, the same major as ElastiCache Serverless, pinned by digest.
   * Bump with {@code docker buildx imagetools inspect valkey/valkey:8-alpine}.
   */
  DockerImageName VALKEY_IMAGE =
      DockerImageName.parse(
          "valkey/valkey@sha256:9971099af41c36e887aabdfe22b80c0fe45df949163dfc9cb434febc57cfc3fc");

  int PORT = 6379;

  /** A GenericContainer gives Boot no image hint, so name the connection details explicitly. */
  @ServiceConnection(name = "redis")
  GenericContainer<?> VALKEY = startedValkey();

  private static GenericContainer<?> startedValkey() {
    GenericContainer<?> valkey =
        new GenericContainer<>(VALKEY_IMAGE).withExposedPorts(PORT).withReuse(true);
    valkey.start();
    return valkey;
  }
}
