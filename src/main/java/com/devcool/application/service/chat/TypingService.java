package com.devcool.application.service.chat;

import com.devcool.application.service.RateLimits;
import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.port.in.TypingUseCase;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@code TYPING}: budgets → membership → publish; never persisted. */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class TypingService implements TypingUseCase {

  private final RateLimitPort rateLimitPort;
  private final ChannelAuthorizer channelAuthorizer;
  private final ChannelEventPublisher channelEventPublisher;

  @Override
  public void typing(TypingCommand command) {
    // Connection first, so a held key doesn't drain the user budget.
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.TYPING_CONNECTION, command.connectionId());
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.TYPING_USER, command.userId());
    channelAuthorizer.requireMembership(command.channelId(), command.userId());
    channelEventPublisher.publishAfterCommit(
        new TypingEvent(command.channelId(), command.userId()), command.connectionId());
  }
}
