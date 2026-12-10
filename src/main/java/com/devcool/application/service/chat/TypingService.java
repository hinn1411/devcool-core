package com.devcool.application.service.chat;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.chat.port.in.TypingUseCase;
import com.devcool.domain.chat.port.in.command.TypingCommand;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@code TYPING}: limiter → membership → publish; never persisted (03 §8). */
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
    throw new UnsupportedOperationException();
  }
}
