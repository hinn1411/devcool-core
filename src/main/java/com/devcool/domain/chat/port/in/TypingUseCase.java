package com.devcool.domain.chat.port.in;

import com.devcool.domain.chat.port.in.command.TypingCommand;

public interface TypingUseCase {
  /** Members only, 1 per 2 s per connection; never persisted (P4-T12). */
  void typing(TypingCommand command);
}
