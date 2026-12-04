package com.devcool.domain.member.port.out;

import com.devcool.domain.member.model.Member;
import com.devcool.domain.member.model.ReadMarker;
import com.devcool.domain.member.model.enums.MemberType;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface MemberPort {
  List<Member> findMembersOfChannelByUserIds(Long channelId, Set<Long> userIds);

  /** The subset of {@code userIds} who are members of the channel, in one query. */
  Set<Long> findMemberUserIds(Long channelId, Set<Long> userIds);

  boolean existMemberOfChannelByUserId(Long channelId, Long userId);

  /** Ids of the user's channels with at most {@code maxMembers} members (presence push, P4-T10). */
  List<Long> findSmallChannelIdsOfUser(Long userId, int maxMembers);

  /** The subset of {@code candidateIds} sharing at least one channel with the user (P4-T10). */
  Set<Long> findCoMemberIds(Long userId, Set<Long> candidateIds);

  /** The user's role in the channel, or empty when the user is not a member. */
  Optional<MemberType> findRoleOfMember(Long channelId, Long userId);

  /**
   * Inserts {@code memberIds} as {@code MEMBER}s, each starting caught up ({@code last_read_seq =
   * channel.last_seq}, so 0 unread). Gap-free only if the caller already holds the channel row lock
   * in this transaction (as {@code increaseTotalMembers} does), so no send commits between the read
   * of {@code last_seq} and the commit. Returns false for an empty set (nothing written).
   */
  boolean addMembers(Long channelId, Set<Long> memberIds);

  /**
   * {@code last_read_seq = GREATEST(last_read_seq, LEAST(seq, channel.last_seq))}; the marker
   * before and after, empty for a non-member.
   */
  Optional<ReadMarker> advanceLastReadSeq(Long channelId, Long userId, long seq);

  /** False when there was no row. */
  boolean removeMember(Long channelId, Long userId);

  /** False when the user is not a member. */
  boolean updateRole(Long channelId, Long userId, MemberType role);
}
