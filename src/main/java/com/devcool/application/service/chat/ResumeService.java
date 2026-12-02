package com.devcool.application.service.chat;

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
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
  @Transactional(readOnly = true)
  public ResumeResult resume(ResumeCommand command) {
    channelAuthorizer.requireMember(command.channelId(), command.userId());
    return replayOrResync(command.channelId(), command.lastSeq());
  }

  /**
   * The gap is exact: seq is gap-free and a tombstone keeps its seq (ADR-0012), so tombstones stay
   * in the replay; a skipped seq would look like a gap and the client would RESUME forever.
   */
  private ResumeResult replayOrResync(Long channelId, long lastSeq) {
    long latestSeq =
        channelPort
            .findLastSeq(channelId) // empty: deleted after the membership check
            .orElseThrow(() -> new ChannelNotFoundException(channelId));
    boolean clientAhead = lastSeq > latestSeq; // stale cache or a DB restore
    if (clientAhead || latestSeq - lastSeq > MAX_REPLAY) {
      return new Resync(latestSeq);
    }
    List<MessageItem> items = messagePort.findAfterSeq(channelId, lastSeq, MAX_REPLAY);
    long upToSeq = items.isEmpty() ? lastSeq : items.getLast().getSeq();
    return new Replay(upToSeq, latestSeq, items);
  }
}
