package com.devcool.domain.member.model;

/** A read marker before and after one advance, with the channel's member count. */
public record ReadMarker(long previousSeq, long seq, int channelMembers) {

  public boolean advanced() {
    return seq > previousSeq;
  }
}
