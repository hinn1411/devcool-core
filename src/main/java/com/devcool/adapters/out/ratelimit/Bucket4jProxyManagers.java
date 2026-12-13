package com.devcool.adapters.out.ratelimit;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;

/** Builds the Lettuce-backed proxy manager the adapter uses (P4-T13). */
public final class Bucket4jProxyManagers {

  /** A full bucket is the default state, so its key can go this long after it refilled. */
  private static final Duration KEEP_AFTER_FULL = Duration.ofSeconds(10);

  private Bucket4jProxyManagers() {}

  /**
   * Opens one connection to Valkey; throws if it can't. One key per bucket (CAS), so the cluster
   * slots behind ElastiCache Serverless never matter (ADR-0006). Every key gets a TTL: a closed
   * connection's bucket expires on its own.
   */
  public static ProxyManager<String> lettuce(RedisClient client, RateLimitProperties properties) {
    return Bucket4jLettuce.casBasedBuilder(
            client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE)))
        .expirationAfterWrite(
            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(KEEP_AFTER_FULL))
        .requestTimeout(properties.requestTimeout())
        .build();
  }
}
