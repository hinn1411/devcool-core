package com.devcool.domain.common;

/** One token bucket per (policy, subject); the scope says what the subject is. */
public enum RateLimitPolicy {
  SEND(Scope.USER),
  EDIT(Scope.USER),
  DELETE(Scope.USER),
  REACT(Scope.USER),
  TYPING_CONNECTION(Scope.CONNECTION),
  TYPING_USER(Scope.USER),
  RESUME_CHANNEL(Scope.USER_CHANNEL),
  RESUME_USER(Scope.USER),
  PING(Scope.CONNECTION),
  PRESENCE_QUERY(Scope.USER),
  DIRECT_CHAT(Scope.USER),
  TICKET(Scope.USER),
  READ_RECEIPT(Scope.USER_CHANNEL),
  PRESENCE_ONLINE(Scope.USER),
  SUBSCRIBE_CONNECTION(Scope.CONNECTION),
  SUBSCRIBE_USER(Scope.USER);

  public enum Scope {
    USER,
    /** Unique per node only; the adapter adds the node id. */
    CONNECTION,
    /** {@code userId:channelId}. */
    USER_CHANNEL
  }

  private final Scope scope;

  RateLimitPolicy(Scope scope) {
    this.scope = scope;
  }

  public Scope scope() {
    return scope;
  }
}
