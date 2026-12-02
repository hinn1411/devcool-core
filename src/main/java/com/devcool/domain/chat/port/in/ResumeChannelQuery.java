package com.devcool.domain.chat.port.in;

import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.port.in.command.ResumeCommand;

/** Design §10. */
public interface ResumeChannelQuery {
  ResumeResult resume(ResumeCommand command);
}
