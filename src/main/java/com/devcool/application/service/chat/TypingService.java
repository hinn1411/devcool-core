package com.devcool.application.service.chat;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.model.TypingEvent;
import com.devcool.domain.chat.port.in.TypingUseCase;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@code TYPING}: limiter → membership → publish; never persisted (03 §8). */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class TypingService implements TypingUseCase {

  private static final String ACTION = "TYPING";
  private static final Duration INTERVAL = Duration.ofSeconds(2);

  private final RateLimitPort rateLimitPort;
  private final ChannelAuthorizer channelAuthorizer;
  private final ChannelEventPublisher channelEventPublisher;

  @Override
  public void typing(TypingCommand command) {
    // In-memory first: a held key must not cost a DB query per frame.
    rateLimitPort
        .tryAcquire(command.connectionId(), ACTION, INTERVAL)
        .ifPresent(
            wait -> {
              throw new RateLimitedException(wait);
            });
    channelAuthorizer.requireMembership(command.channelId(), command.userId());
    channelEventPublisher.publishAfterCommit(
        new TypingEvent(command.channelId(), command.userId()), command.connectionId());
  }
}
