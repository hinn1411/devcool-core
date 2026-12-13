package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.channel.exception.ChannelNotFoundException;
import com.devcool.domain.channel.port.out.ChannelPort;
import com.devcool.domain.chat.model.MessageItem;
import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.model.ResumeResult.Replay;
import com.devcool.domain.chat.model.ResumeResult.Resync;
import com.devcool.domain.chat.model.enums.ContentType;
import com.devcool.domain.chat.port.in.command.ResumeCommand;
import com.devcool.domain.chat.port.out.MessagePort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.exception.MemberNotFoundException;
import com.devcool.domain.member.port.out.MemberPort;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** RESUME (P4-T09): replay ≤ 200 in seq order, else resync; members only. */
@ExtendWith(MockitoExtension.class)
class ResumeServiceTest {

  private static final long CHANNEL = 42L, ALICE = 10L;
  private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

  @Mock private ChannelPort channelPort;
  @Mock private MemberPort memberPort;
  @Mock private MessagePort messagePort;
  @Mock private RateLimitPort rateLimitPort;

  private ResumeService service;

  @BeforeEach
  void setUp() {
    service =
        new ResumeService(
            new ChannelAuthorizer(channelPort, memberPort),
            channelPort,
            messagePort,
            rateLimitPort);
  }

  /** P4-T13 #3: rapid resumes of one channel spend the (user, channel) budget first. */
  @Test
  void overTheChannelBudget_isRateLimited_withoutTouchingTheUserBudgetOrTheDb() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.RESUME_CHANNEL, "10:42"))
        .thenReturn(Optional.of(Duration.ofMillis(1800)));

    assertThatThrownBy(() -> service.resume(new ResumeCommand(ALICE, CHANNEL, 40L)))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofMillis(1800)));
    verify(rateLimitPort, never()).tryAcquire(RateLimitPolicy.RESUME_USER, "10");
    verifyNoInteractions(channelPort, memberPort, messagePort);
  }

  /** P4-T13 #3: resumes spread over many channels hit the per-user budget. */
  @Test
  void overTheUserBudget_isRateLimited_beforeTheMembershipCheck() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.RESUME_CHANNEL, "10:42"))
        .thenReturn(Optional.empty());
    when(rateLimitPort.tryAcquire(RateLimitPolicy.RESUME_USER, "10"))
        .thenReturn(Optional.of(Duration.ofSeconds(2)));

    assertThatThrownBy(() -> service.resume(new ResumeCommand(ALICE, CHANNEL, 40L)))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofSeconds(2)));
    verifyNoInteractions(channelPort, memberPort, messagePort);
  }

  /** P4-T13 #2: both budgets are taken before membership (the cheap check first). */
  @Test
  void resume_takesBothBudgets_beforeTheMembershipCheck() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(40L));

    service.resume(new ResumeCommand(ALICE, CHANNEL, 40L));

    InOrder order = inOrder(rateLimitPort, channelPort);
    order.verify(rateLimitPort).tryAcquire(RateLimitPolicy.RESUME_CHANNEL, "10:42");
    order.verify(rateLimitPort).tryAcquire(RateLimitPolicy.RESUME_USER, "10");
    order.verify(channelPort).existById(CHANNEL);
  }

  @Test
  void gapWithinCap_replaysTheMissedMessagesInSeqOrder_withTombstones() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(44L));
    List<MessageItem> missed = List.of(live(41), tombstone(42), live(43), live(44));
    when(messagePort.findAfterSeq(CHANNEL, 40L, ResumeService.MAX_REPLAY)).thenReturn(missed);

    ResumeResult result = service.resume(new ResumeCommand(ALICE, CHANNEL, 40L));

    assertThat(result).isInstanceOf(Replay.class);
    Replay replay = (Replay) result;
    assertThat(replay.items()).extracting(MessageItem::getSeq).containsExactly(41L, 42L, 43L, 44L);
    assertThat(replay.items().get(1).getDeletedTime()).isNotNull();
    assertThat(replay.upToSeq()).isEqualTo(44L);
    assertThat(replay.latestSeq()).isEqualTo(44L);
  }

  @Test
  void gapOfExactlyTheCap_isStillReplayed() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(300L));
    List<MessageItem> missed = LongStream.rangeClosed(101, 300).mapToObj(this::live).toList();
    when(messagePort.findAfterSeq(CHANNEL, 100L, ResumeService.MAX_REPLAY)).thenReturn(missed);

    ResumeResult result = service.resume(new ResumeCommand(ALICE, CHANNEL, 100L));

    assertThat(result).isInstanceOf(Replay.class);
    assertThat(((Replay) result).items()).hasSize(200);
    assertThat(((Replay) result).upToSeq()).isEqualTo(300L);
  }

  @Test
  void noGap_replaysNothing_andUpToSeqIsTheClientsLastSeq() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(40L));

    ResumeResult result = service.resume(new ResumeCommand(ALICE, CHANNEL, 40L));

    assertThat(result).isEqualTo(new Replay(40L, 40L, List.of()));
  }

  @Test
  void gapOverTheCap_asksForResync_withoutReadingMessages() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(301L));

    ResumeResult result = service.resume(new ResumeCommand(ALICE, CHANNEL, 100L));

    assertThat(result).isEqualTo(new Resync(301L));
    verify(messagePort, never()).findAfterSeq(anyLong(), anyLong(), anyInt());
  }

  @Test
  void lastSeqAheadOfTheChannel_asksForResync() {
    member();
    when(channelPort.findLastSeq(CHANNEL)).thenReturn(Optional.of(40L));

    ResumeResult result = service.resume(new ResumeCommand(ALICE, CHANNEL, 41L));

    assertThat(result).isEqualTo(new Resync(40L));
    verify(messagePort, never()).findAfterSeq(anyLong(), anyLong(), anyInt());
  }

  @Test
  void nonMember_isRejected_beforeAnySeqOrMessageRead() {
    when(channelPort.existById(CHANNEL)).thenReturn(true);
    when(memberPort.existMemberOfChannelByUserId(CHANNEL, ALICE)).thenReturn(false);

    assertThatThrownBy(() -> service.resume(new ResumeCommand(ALICE, CHANNEL, 40L)))
        .isInstanceOf(MemberNotFoundException.class);
    verify(channelPort, never()).findLastSeq(any());
    verify(messagePort, never()).findAfterSeq(anyLong(), anyLong(), anyInt());
  }

  @Test
  void unknownChannel_isNotFound() {
    when(channelPort.existById(CHANNEL)).thenReturn(false);

    assertThatThrownBy(() -> service.resume(new ResumeCommand(ALICE, CHANNEL, 40L)))
        .isInstanceOf(ChannelNotFoundException.class);
    verify(channelPort, never()).findLastSeq(any());
  }

  private void member() {
    when(channelPort.existById(CHANNEL)).thenReturn(true);
    when(memberPort.existMemberOfChannelByUserId(CHANNEL, ALICE)).thenReturn(true);
  }

  private MessageItem live(long seq) {
    return MessageItem.builder()
        .id(1000 + seq)
        .channelId(CHANNEL)
        .seq(seq)
        .userId(ALICE)
        .contentType(ContentType.TEXT)
        .content("m" + seq)
        .createdTime(T0.plusSeconds(seq))
        .build();
  }

  private MessageItem tombstone(long seq) {
    return MessageItem.builder()
        .id(1000 + seq)
        .channelId(CHANNEL)
        .seq(seq)
        .userId(ALICE)
        .contentType(ContentType.TEXT)
        .createdTime(T0.plusSeconds(seq))
        .deletedTime(T0.plusSeconds(500))
        .build();
  }
}
