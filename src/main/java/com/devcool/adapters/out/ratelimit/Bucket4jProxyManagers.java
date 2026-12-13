package com.devcool.adapters.out.ratelimit;

import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.lettuce.core.RedisClient;

/** Builds the Lettuce-backed proxy manager the adapter uses (P4-T13). */
public final class Bucket4jProxyManagers {

  private Bucket4jProxyManagers() {}

  /** Opens one connection to Valkey; throws if it can't. */
  public static ProxyManager<String> lettuce(RedisClient client, RateLimitProperties properties) {
    throw new UnsupportedOperationException();
  }
}
