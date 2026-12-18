package com.devcool.adapters.out.persistence.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.adapters.out.persistence.channel.entity.ChannelEntity;
import com.devcool.adapters.out.persistence.member.entity.MemberEntity;
import com.devcool.adapters.out.persistence.member.mapper.MemberMapperImpl;
import com.devcool.adapters.out.persistence.user.entity.UserEntity;
import com.devcool.domain.channel.model.enums.BoundaryType;
import com.devcool.domain.channel.model.enums.ChannelType;
import com.devcool.domain.member.model.ReadMarker;
import com.devcool.domain.member.model.enums.MemberType;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.user.model.enums.Role;
import com.devcool.domain.user.model.enums.UserStatus;
import com.devcool.support.AbstractJpaIT;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;

/** MemberPort read marker on real Postgres (P3-T10 loop 1). */
@Import({MemberAdapter.class, MemberMapperImpl.class})
class MemberAdapterIT extends AbstractJpaIT {

  private static final long LAST_SEQ = 10;

  @Autowired MemberPort members;
  @Autowired TestEntityManager em;

  private UserEntity alice;
  private ChannelEntity channel;

  @BeforeEach
  void seed() {
    alice = user();
    channel = channel(alice);
    member(alice, channel);
    setLastSeq(channel, LAST_SEQ);
  }

  @Test
  void advance_movesForward_neverBack() {
    assertThat(members.advanceLastReadSeq(channel.getId(), alice.getId(), 5))
        .contains(new ReadMarker(0, 5, 1));
    assertThat(members.advanceLastReadSeq(channel.getId(), alice.getId(), 3))
        .contains(new ReadMarker(5, 5, 1));

    assertThat(lastReadSeq(alice, channel)).isEqualTo(5);
  }

  @Test
  void advance_clampsToLastSeq() {
    assertThat(members.advanceLastReadSeq(channel.getId(), alice.getId(), 9_999))
        .contains(new ReadMarker(0, LAST_SEQ, 1));

    assertThat(lastReadSeq(alice, channel)).isEqualTo(LAST_SEQ);
  }

  /** P4-T13b #1: the receipt's ≤ 50 check rides on the same UPDATE, no extra query. */
  @Test
  void advance_returnsTheChannelsMemberCount() {
    channel.setTotalOfMembers(51);
    em.flush();

    assertThat(members.advanceLastReadSeq(channel.getId(), alice.getId(), 5))
        .contains(new ReadMarker(0, 5, 51));
  }

  @Test
  void advance_nonMember_matchesNoRow() {
    UserEntity outsider = user();

    assertThat(members.advanceLastReadSeq(channel.getId(), outsider.getId(), 5)).isEmpty();
    assertThat(lastReadSeq(alice, channel)).isZero();
  }

  /** P4-T07: delivery's batched membership re-check. */
  @Test
  void findMemberUserIds_returnsOnlyMembersOfThatChannel() {
    UserEntity bob = user();
    UserEntity elsewhere = user();
    UserEntity outsider = user();
    member(bob, channel);
    member(elsewhere, channel(elsewhere));

    assertThat(
            members.findMemberUserIds(
                channel.getId(),
                Set.of(alice.getId(), bob.getId(), elsewhere.getId(), outsider.getId())))
        .containsExactlyInAnyOrder(alice.getId(), bob.getId());
  }

  /** P4-T10 #1: presence is pushed only to channels with at most 50 members. */
  @Test
  void findSmallChannelIdsOfUser_includesUpTo50_excludes51AndOthers() {
    ChannelEntity fifty = channel(alice);
    fifty.setTotalOfMembers(50);
    member(alice, fifty);
    ChannelEntity fiftyOne = channel(alice);
    fiftyOne.setTotalOfMembers(51);
    member(alice, fiftyOne);
    UserEntity bob = user();
    member(bob, channel(bob));
    em.flush();

    assertThat(members.findSmallChannelIdsOfUser(alice.getId(), 50))
        .containsExactlyInAnyOrder(channel.getId(), fifty.getId());
  }

  /** P4-T10 slice D: presence pull sees only users sharing a channel with the caller. */
  @Test
  void findCoMemberIds_keepsOnlyUsersSharingAChannel() {
    UserEntity bob = user();
    member(bob, channel);
    UserEntity carol = user();
    member(carol, channel(carol));

    assertThat(members.findCoMemberIds(alice.getId(), Set.of(bob.getId(), carol.getId(), -1L)))
        .containsExactly(bob.getId());
  }

  /** P3-T10: a member added to a channel with history starts with 0 unread. */
  @Test
  void addMembers_startCaughtUpAtLastSeq() {
    UserEntity bob = user();
    UserEntity carol = user();

    members.addMembers(channel.getId(), Set.of(bob.getId(), carol.getId()));

    assertThat(lastReadSeq(bob, channel)).isEqualTo(LAST_SEQ);
    assertThat(lastReadSeq(carol, channel)).isEqualTo(LAST_SEQ);
  }

  // ---- seed helpers ----------------------------------------------------------------------------

  private long lastReadSeq(UserEntity user, ChannelEntity in) {
    em.flush();
    em.clear();
    return ((Number)
            em.getEntityManager()
                .createNativeQuery(
                    "select last_read_seq from member where user_id = ?1 and channel_id = ?2")
                .setParameter(1, user.getId())
                .setParameter(2, in.getId())
                .getSingleResult())
        .longValue();
  }

  private void setLastSeq(ChannelEntity target, long lastSeq) {
    em.flush();
    em.getEntityManager()
        .createNativeQuery("update channel set last_seq = ?1 where id = ?2")
        .setParameter(1, lastSeq)
        .setParameter(2, target.getId())
        .executeUpdate();
  }

  private UserEntity user() {
    UserEntity user = new UserEntity();
    String unique = UUID.randomUUID().toString().substring(0, 8);
    user.setUsername("u-" + unique);
    user.setEmail(unique + "@test.dev");
    user.setName("User " + unique);
    user.setRole(Role.USER);
    user.setStatus(UserStatus.ACTIVE);
    return em.persist(user);
  }

  private ChannelEntity channel(UserEntity creator) {
    ChannelEntity channel = new ChannelEntity();
    channel.setName("read-state");
    channel.setBoundaryType(BoundaryType.PUBLIC);
    channel.setChannelType(ChannelType.LOUNGE);
    channel.setTotalOfMembers(1);
    channel.setCreator(creator);
    return em.persist(channel);
  }

  private void member(UserEntity user, ChannelEntity in) {
    em.persist(
        MemberEntity.builder()
            .user(user)
            .channel(in)
            .role(MemberType.CREATOR)
            .joinedTime(Instant.now())
            .build());
  }
}
