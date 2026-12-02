package com.devcool.domain.chat.port.in;

import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.port.in.command.ResumeCommand;

/** Replays what a member missed after {@code lastSeq}, or says to reload (design §10, P4-T09). */
public interface ResumeChannelQuery {
  ResumeResult resume(ResumeCommand command);
}
