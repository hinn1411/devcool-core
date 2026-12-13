package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.exception.MemberNotFoundException;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T12 + P4-T13: connection budget → user budget → membership → publish; never persisted. */
@ExtendWith(MockitoExtension.class)
class TypingServiceTest {

  private static final TypingCommand COMMAND = new TypingCommand("conn-1", 42L, 7L);

  @Mock private RateLimitPort rateLimitPort;
  @Mock private ChannelAuthorizer channelAuthorizer;
  @Mock private ChannelEventPublisher channelEventPublisher;
  @InjectMocks private TypingService service;

  /** Done when #1, #6: the only side effect is one publish that skips the sender's socket. */
  @Test
  void memberTyping_publishesOneTypingEvent_skippingTheSendersConnection() {
    service.typing(COMMAND);

    verify(channelAuthorizer).requireMembership(42L, 7L);
    verify(channelEventPublisher).publishAfterCommit(new TypingEvent(42L, 7L), "conn-1");
    verifyNoMoreInteractions(channelEventPublisher);
  }

  /** P4-T13 #4: a throttled connection costs no DB query and doesn't spend the user budget. */
  @Test
  void overTheConnectionBudget_isRateLimited_beforeTheUserBudgetAndMembership() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.TYPING_CONNECTION, "conn-1"))
        .thenReturn(Optional.of(Duration.ofMillis(1500)));

    assertThatThrownBy(() -> service.typing(COMMAND))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofMillis(1500)));
    verify(rateLimitPort, never()).tryAcquire(RateLimitPolicy.TYPING_USER, "7");
    verifyNoInteractions(channelAuthorizer, channelEventPublisher);
  }

  /** P4-T13 #4: ten tabs of one user can't type ten times as often. */
  @Test
  void overTheUserBudget_isRateLimited_withoutMembershipQueryOrPublish() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.TYPING_CONNECTION, "conn-1"))
        .thenReturn(Optional.empty());
    when(rateLimitPort.tryAcquire(RateLimitPolicy.TYPING_USER, "7"))
        .thenReturn(Optional.of(Duration.ofMillis(400)));

    assertThatThrownBy(() -> service.typing(COMMAND))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofMillis(400)));
    verifyNoInteractions(channelAuthorizer, channelEventPublisher);
  }

  /** Done when #3: the cheap checks guard the DB. */
  @Test
  void bothBudgetsRunBeforeTheMembershipQuery() {
    service.typing(COMMAND);

    InOrder order = inOrder(rateLimitPort, channelAuthorizer, channelEventPublisher);
    order.verify(rateLimitPort).tryAcquire(RateLimitPolicy.TYPING_CONNECTION, "conn-1");
    order.verify(rateLimitPort).tryAcquire(RateLimitPolicy.TYPING_USER, "7");
    order.verify(channelAuthorizer).requireMembership(42L, 7L);
    order.verify(channelEventPublisher).publishAfterCommit(new TypingEvent(42L, 7L), "conn-1");
  }

  /** Done when #3 (negative authz): a non-member's typing reaches nobody. */
  @Test
  void nonMember_isRejected_andNothingIsPublished() {
    doThrow(new MemberNotFoundException(7L)).when(channelAuthorizer).requireMembership(42L, 7L);

    assertThatThrownBy(() -> service.typing(COMMAND)).isInstanceOf(MemberNotFoundException.class);
    verifyNoInteractions(channelEventPublisher);
  }
}
