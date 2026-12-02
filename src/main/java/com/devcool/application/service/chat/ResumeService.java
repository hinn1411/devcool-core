package com.devcool.application.service.chat;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.channel.port.out.ChannelPort;
import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.port.in.ResumeChannelQuery;
import com.devcool.domain.chat.port.in.command.ResumeCommand;
import com.devcool.domain.chat.port.out.MessagePort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** RESUME (design §10, P4-T09): authorize → compare seqs → replay ≤ 200 or resync. */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the ports; they are shared stateless beans, not owned state")
public class ResumeService implements ResumeChannelQuery {
  static final int MAX_REPLAY = 200;

  private final ChannelAuthorizer channelAuthorizer;
  private final ChannelPort channelPort;
  private final MessagePort messagePort;

  @Override
  public ResumeResult resume(ResumeCommand command) {
    throw new UnsupportedOperationException("P4-T09 Red");
  }
}
