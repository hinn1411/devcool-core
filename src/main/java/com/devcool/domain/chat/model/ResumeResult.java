package com.devcool.domain.chat.model;

import java.util.List;

/** Outcome of a RESUME: the missed messages in seq order, or "reload over REST". */
public sealed interface ResumeResult {

  /**
   * Messages after the client's lastSeq, seq ASC, tombstones included. {@code upToSeq} is the last
   * item's seq (the client's lastSeq when empty); {@code latestSeq} is the channel's last_seq.
   */
  record Replay(long upToSeq, long latestSeq, List<MessageItem> items) implements ResumeResult {
    public Replay {
      items = List.copyOf(items);
    }
  }

  /** Too far behind (or ahead): drop the cache and load the newest page. */
  record Resync(long latestSeq) implements ResumeResult {}
}
