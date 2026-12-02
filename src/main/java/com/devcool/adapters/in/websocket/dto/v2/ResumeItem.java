package com.devcool.adapters.in.websocket.dto.v2;

import com.devcool.domain.chat.model.MessageItem;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * One replayed seq. {@code NEW} carries the {@link MessageNewPayload} fields; {@code DELETED} only
 * {@code messageId, seq, createdTime} (a tombstone keeps its seq, ADR-0012).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResumeItem(
    Kind kind,
    Long messageId,
    Long seq,
    Long senderId,
    String contentType,
    String content,
    Long replyToId,
    Instant createdTime) {

  public enum Kind {
    NEW,
    DELETED
  }

  public static ResumeItem from(MessageItem item) {
    if (item.getDeletedTime() != null) {
      return new ResumeItem(
          Kind.DELETED, item.getId(), item.getSeq(), null, null, null, null, item.getCreatedTime());
    }
    return new ResumeItem(
        Kind.NEW,
        item.getId(),
        item.getSeq(),
        item.getUserId(),
        item.getContentType().name(),
        item.getContent(),
        item.getReplyTo() == null ? null : item.getReplyTo().id(),
        item.getCreatedTime());
  }
}
