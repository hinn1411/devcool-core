package com.devcool.domain.chat.model;

import java.util.List;

/** RESUME outcome: missed messages, or reload over REST. */
public sealed interface ResumeResult {

  /** Seq ASC, tombstones included; {@code upToSeq} = last item's seq, or lastSeq if none. */
  record Replay(long upToSeq, long latestSeq, List<MessageItem> items) implements ResumeResult {
    public Replay {
      items = List.copyOf(items);
    }
  }

  record Resync(long latestSeq) implements ResumeResult {}
}
