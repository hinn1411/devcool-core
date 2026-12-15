package com.devcool.adapters.out.ratelimit;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;

/** Lettuce-backed Bucket4j proxy manager. */
public final class Bucket4jProxyManagers {

  /** A full bucket equals no key, so it expires this long after refilling. */
  private static final Duration KEEP_AFTER_FULL = Duration.ofSeconds(10);

  private Bucket4jProxyManagers() {}

  /** Connects now, or throws. One key per bucket, so cluster slots don't matter (ADR-0006). */
  public static ProxyManager<String> lettuce(RedisClient client, RateLimitProperties properties) {
    return Bucket4jLettuce.casBasedBuilder(
            client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE)))
        .expirationAfterWrite(
            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(KEEP_AFTER_FULL))
        .requestTimeout(properties.requestTimeout())
        .build();
  }
}
