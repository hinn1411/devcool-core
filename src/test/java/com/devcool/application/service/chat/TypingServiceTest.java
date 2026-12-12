package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.port.in.command.TypingCommand;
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

/** P4-T12: limiter → membership → publish; never persisted. */
@ExtendWith(MockitoExtension.class)
class TypingServiceTest {

  private static final Duration INTERVAL = Duration.ofSeconds(2);
  private static final TypingCommand COMMAND = new TypingCommand("conn-1", 42L, 7L);

  @Mock private RateLimitPort rateLimitPort;
  @Mock private ChannelAuthorizer channelAuthorizer;
  @Mock private ChannelEventPublisher channelEventPublisher;
  @InjectMocks private TypingService service;

  /** Done when #1, #6: the only side effect is one publish that skips the sender's socket. */
  @Test
  void memberTyping_publishesOneTypingEvent_skippingTheSendersConnection() {
    when(rateLimitPort.tryAcquire("conn-1", "TYPING", INTERVAL)).thenReturn(Optional.empty());

    service.typing(COMMAND);

    verify(channelAuthorizer).requireMembership(42L, 7L);
    verify(channelEventPublisher).publishAfterCommit(new TypingEvent(42L, 7L), "conn-1");
    verifyNoMoreInteractions(channelEventPublisher);
  }

  /** Done when #2, #3: a throttled frame costs no DB query and publishes nothing. */
  @Test
  void throttledFrame_isRateLimitedWithTheWait_withoutMembershipQueryOrPublish() {
    when(rateLimitPort.tryAcquire("conn-1", "TYPING", INTERVAL))
        .thenReturn(Optional.of(Duration.ofMillis(1500)));

    assertThatThrownBy(() -> service.typing(COMMAND))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofMillis(1500)));
    verifyNoInteractions(channelAuthorizer, channelEventPublisher);
  }

  /** Done when #3: the cheap in-memory check guards the DB. */
  @Test
  void limiterRunsBeforeTheMembershipQuery() {
    when(rateLimitPort.tryAcquire("conn-1", "TYPING", INTERVAL)).thenReturn(Optional.empty());

    service.typing(COMMAND);

    InOrder order = inOrder(rateLimitPort, channelAuthorizer, channelEventPublisher);
    order.verify(rateLimitPort).tryAcquire("conn-1", "TYPING", INTERVAL);
    order.verify(channelAuthorizer).requireMembership(42L, 7L);
    order.verify(channelEventPublisher).publishAfterCommit(new TypingEvent(42L, 7L), "conn-1");
  }

  /** Done when #3 (negative authz): a non-member's typing reaches nobody. */
  @Test
  void nonMember_isRejected_andNothingIsPublished() {
    when(rateLimitPort.tryAcquire("conn-1", "TYPING", INTERVAL)).thenReturn(Optional.empty());
    doThrow(new MemberNotFoundException(7L)).when(channelAuthorizer).requireMembership(42L, 7L);

    assertThatThrownBy(() -> service.typing(COMMAND)).isInstanceOf(MemberNotFoundException.class);
    verifyNoInteractions(channelEventPublisher);
  }
}
