package com.devcool.adapters.out.persistence.member.projection;

/** The read marker before and after one advance, with the channel's member count. */
public interface ReadMarkerRow {
  Long getPreviousSeq();

  Long getSeq();

  Integer getChannelMembers();
}
