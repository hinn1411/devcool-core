package com.devcool.application.service.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.channel.exception.ChannelNotFoundException;
import com.devcool.domain.channel.port.in.command.MarkChannelReadCommand;
import com.devcool.domain.chat.model.ReadReceiptEvent;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.model.ReadMarker;
import com.devcool.domain.member.port.out.MemberPort;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * One guarded UPDATE (non-member = 404); a receipt only when the marker moves. P4-T13b #1: only to
 * channels with ≤ 50 members, 1 per 2 s per (user, channel); a throttled READ still persists.
 */
@ExtendWith(MockitoExtension.class)
class ReadStateServiceTest {

  private static final long CHANNEL = 1L, ALICE = 10L, SEQ = 42L;
  private static final int SMALL = 3;

  @Mock private MemberPort memberPort;
  @Mock private ChannelEventPublisher eventPublisher;
  @Mock private RateLimitPort rateLimitPort;

  private ReadStateService service;

  @BeforeEach
  void setUp() {
    service = new ReadStateService(memberPort, eventPublisher, rateLimitPort);
  }

  @Test
  void member_advancesTheirOwnMarker() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ))
        .thenReturn(Optional.of(new ReadMarker(5, SEQ, SMALL)));

    service.markRead(new MarkChannelReadCommand(CHANNEL, ALICE, SEQ));

    verify(memberPort).advanceLastReadSeq(CHANNEL, ALICE, SEQ);
  }

  @Test
  void nonMember_is404() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.markRead(new MarkChannelReadCommand(CHANNEL, ALICE, SEQ)))
        .isInstanceOf(ChannelNotFoundException.class);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void advance_returnsTheClampedMarker_andPublishesAReceipt_skippingTheActorsSocket() {
    // Asked for 42, the channel's last seq is 30.
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ))
        .thenReturn(Optional.of(new ReadMarker(5, 30, SMALL)));

    long marker = service.markRead(new MarkChannelReadCommand("conn-a", CHANNEL, ALICE, SEQ));

    assertThat(marker).isEqualTo(30);
    verify(eventPublisher).publishAfterCommit(new ReadReceiptEvent(CHANNEL, ALICE, 30), "conn-a");
  }

  @Test
  void olderOrSameSeq_returnsTheCurrentMarker_andPublishesNothing() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, 3))
        .thenReturn(Optional.of(new ReadMarker(SEQ, SEQ, SMALL)));

    long marker = service.markRead(new MarkChannelReadCommand(CHANNEL, ALICE, 3));

    assertThat(marker).isEqualTo(SEQ);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void receipt_takesTheBudgetOfUserInChannel() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ))
        .thenReturn(Optional.of(new ReadMarker(5, SEQ, 50)));

    service.markRead(new MarkChannelReadCommand("conn-a", CHANNEL, ALICE, SEQ));

    verify(rateLimitPort).tryAcquire(RateLimitPolicy.READ_RECEIPT, "10:1");
    verify(eventPublisher).publishAfterCommit(new ReadReceiptEvent(CHANNEL, ALICE, SEQ), "conn-a");
  }

  @Test
  void throttledRead_stillAdvancesTheMarker_butSkipsTheReceipt() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ))
        .thenReturn(Optional.of(new ReadMarker(5, SEQ, SMALL)));
    when(rateLimitPort.tryAcquire(RateLimitPolicy.READ_RECEIPT, "10:1"))
        .thenReturn(Optional.of(Duration.ofSeconds(2)));

    long marker = service.markRead(new MarkChannelReadCommand("conn-a", CHANNEL, ALICE, SEQ));

    assertThat(marker).isEqualTo(SEQ);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void channelOverFiftyMembers_neverGetsAReceipt_andSpendsNoBudget() {
    when(memberPort.advanceLastReadSeq(CHANNEL, ALICE, SEQ))
        .thenReturn(Optional.of(new ReadMarker(5, SEQ, 51)));

    long marker = service.markRead(new MarkChannelReadCommand("conn-a", CHANNEL, ALICE, SEQ));

    assertThat(marker).isEqualTo(SEQ);
    verifyNoInteractions(eventPublisher, rateLimitPort);
  }
}
