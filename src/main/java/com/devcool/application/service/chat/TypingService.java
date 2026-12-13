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

/** {@code TYPING}: connection + user budgets → membership → publish; never persisted (03 §8). */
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
    // Connection first: a held key must not drain the user's budget or cost a DB query per frame.
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.TYPING_CONNECTION, command.connectionId());
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.TYPING_USER, command.userId());
    channelAuthorizer.requireMembership(command.channelId(), command.userId());
    channelEventPublisher.publishAfterCommit(
        new TypingEvent(command.channelId(), command.userId()), command.connectionId());
  }
}
