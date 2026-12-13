package com.devcool.domain.common;

/**
 * One token bucket per (policy, subject), shared by every task (P4-T13). Budgets are configured per
 * policy in the adapter; the scope says what the subject is.
 */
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
  TICKET(Scope.USER);

  /** What the subject identifies. */
  public enum Scope {
    /** {@code userId}. */
    USER,
    /** {@code connectionId}: unique per node only, so the adapter qualifies it. */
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
