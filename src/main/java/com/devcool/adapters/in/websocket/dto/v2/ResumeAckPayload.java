package com.devcool.adapters.in.websocket.dto.v2;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** RESUME's ACK: {@code {upToSeq, items}} or {@code {resync: true, latestSeq}}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResumeAckPayload(
    Long upToSeq, List<ResumeItem> items, Boolean resync, Long latestSeq) {

  public ResumeAckPayload {
    items = items == null ? null : List.copyOf(items);
  }

  public static ResumeAckPayload replay(long upToSeq, List<ResumeItem> items) {
    return new ResumeAckPayload(upToSeq, items, null, null);
  }

  public static ResumeAckPayload resync(long latestSeq) {
    return new ResumeAckPayload(null, null, true, latestSeq);
  }
}
