package com.devcool.adapters.out.persistence.member;

import com.devcool.adapters.out.persistence.channel.entity.ChannelEntity;
import com.devcool.adapters.out.persistence.member.entity.MemberEntity;
import com.devcool.adapters.out.persistence.member.mapper.MemberMapper;
import com.devcool.adapters.out.persistence.member.repository.MemberRepository;
import com.devcool.adapters.out.persistence.user.entity.UserEntity;
import com.devcool.domain.member.model.Member;
import com.devcool.domain.member.model.ReadMarker;
import com.devcool.domain.member.model.enums.MemberType;
import com.devcool.domain.member.port.out.MemberPort;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class MemberAdapter implements MemberPort {
  private final MemberMapper mapper;
  private final MemberRepository repo;
  private final EntityManager em;

  @Override
  public List<Member> findMembersOfChannelByUserIds(Long channelId, Set<Long> userIds) {
    return repo.findByChannel_IdAndUser_IdIn(channelId, userIds).stream()
        .map(mapper::toDomain)
        .toList();
  }

  @Override
  public List<Long> findSmallChannelIdsOfUser(Long userId, int maxMembers) {
    return repo.findChannelIdsByUserIdWithAtMostMembers(userId, maxMembers);
  }

  @Override
  public Set<Long> findCoMemberIds(Long userId, Set<Long> candidateIds) {
    if (candidateIds.isEmpty()) {
      return Set.of();
    }
    return repo.findCoMemberIds(userId, candidateIds);
  }

  @Override
  public Set<Long> findMemberUserIds(Long channelId, Set<Long> userIds) {
    if (userIds.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(repo.findUserIdsByChannelIdAndUserIdIn(channelId, userIds));
  }

  @Override
  public boolean existMemberOfChannelByUserId(Long channelId, Long userId) {
    return repo.existsByChannel_IdAndUser_Id(channelId, userId);
  }

  @Override
  public Optional<MemberType> findRoleOfMember(Long channelId, Long userId) {
    return repo.findRoleByChannelIdAndUserId(channelId, userId);
  }

  @Override
  public boolean addMembers(Long channelId, Set<Long> memberIds) {
    if (memberIds.isEmpty()) {
      return false; // IN () is a syntax error in Postgres
    }
    ChannelEntity channelRef = em.getReference(ChannelEntity.class, channelId);
    List<MemberEntity> memberEntities =
        memberIds.stream()
            .map(
                memberId ->
                    MemberEntity.builder()
                        .channel(channelRef)
                        .role(MemberType.MEMBER)
                        .joinedTime(Instant.now())
                        .user(em.getReference(UserEntity.class, memberId))
                        .build())
            .toList();
    int saved = repo.saveAll(memberEntities).size();
    // last_read_seq is read-only on the entity, so the starting marker is set in SQL.
    int caughtUp = repo.catchUpMembers(channelId, memberIds);
    if (caughtUp != saved) {
      // Throwing rolls back the caller's transaction: no member is left starting at 0.
      throw new IllegalStateException(
          "Caught up " + caughtUp + " of " + saved + " new members in channel " + channelId);
    }
    return saved > 0;
  }

  @Override
  public Optional<ReadMarker> advanceLastReadSeq(Long channelId, Long userId, long seq) {
    return repo.advanceLastReadSeq(channelId, userId, seq)
        .map(row -> new ReadMarker(row.getPreviousSeq(), row.getSeq(), row.getChannelMembers()));
  }

  @Override
  public boolean removeMember(Long channelId, Long userId) {
    return repo.deleteByChannelIdAndUserId(channelId, userId) > 0;
  }

  @Override
  public boolean updateRole(Long channelId, Long userId, MemberType role) {
    return repo.updateRole(channelId, userId, role) > 0;
  }
}
