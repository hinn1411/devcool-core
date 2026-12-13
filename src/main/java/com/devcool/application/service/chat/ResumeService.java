package com.devcool.application.service.chat;

import com.devcool.application.service.RateLimits;
import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.domain.channel.exception.ChannelNotFoundException;
import com.devcool.domain.channel.port.out.ChannelPort;
import com.devcool.domain.chat.model.MessageItem;
import com.devcool.domain.chat.model.ResumeResult;
import com.devcool.domain.chat.model.ResumeResult.Replay;
import com.devcool.domain.chat.model.ResumeResult.Resync;
import com.devcool.domain.chat.port.in.ResumeChannelQuery;
import com.devcool.domain.chat.port.in.command.ResumeCommand;
import com.devcool.domain.chat.port.out.MessagePort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Replay ≤ 200 missed messages, else resync (design §10). */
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
  private final RateLimitPort rateLimitPort;

  @Override
  @Transactional(readOnly = true)
  public ResumeResult resume(ResumeCommand command) {
    // Per channel first: rapid resumes of one channel don't drain the user's budget.
    RateLimits.acquire(
        rateLimitPort,
        RateLimitPolicy.RESUME_CHANNEL,
        command.userId() + ":" + command.channelId());
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.RESUME_USER, command.userId());
    channelAuthorizer.requireMember(command.channelId(), command.userId());
    return replayOrResync(command.channelId(), command.lastSeq());
  }

  /** Seq is gap-free (ADR-0012); keep tombstones or the client sees a gap and resumes forever. */
  private ResumeResult replayOrResync(Long channelId, long lastSeq) {
    long latestSeq =
        channelPort
            .findLastSeq(channelId)
            .orElseThrow(() -> new ChannelNotFoundException(channelId));
    boolean clientAhead = lastSeq > latestSeq;
    if (clientAhead || latestSeq - lastSeq > MAX_REPLAY) {
      return new Resync(latestSeq);
    }
    List<MessageItem> items = messagePort.findAfterSeq(channelId, lastSeq, MAX_REPLAY);
    long upToSeq = items.isEmpty() ? lastSeq : items.getLast().getSeq();
    return new Replay(upToSeq, latestSeq, items);
  }
}
