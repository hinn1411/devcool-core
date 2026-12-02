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
   * TODO(human), P4-T09 core (mode B). Decide replay vs resync for a member: - latestSeq =
   * channelPort.findLastSeq(channelId); empty (channel deleted after the membership check) →
   * ChannelNotFoundException. - lastSeq > latestSeq (client ahead: stale cache, DB restore) →
   * Resync(latestSeq). - gap = latestSeq − lastSeq is exact: seq is gap-free and tombstones keep
   * theirs (ADR-0012). gap > MAX_REPLAY → Resync(latestSeq), without reading any message. -
   * Otherwise items = messagePort.findAfterSeq(channelId, lastSeq, MAX_REPLAY) (seq ASC, tombstones
   * included) → Replay(upToSeq, latestSeq, items); upToSeq = the last item's seq, or lastSeq when
   * items is empty. Don't filter tombstones: a skipped seq looks like a gap to the client, which
   * would RESUME forever. Tests: ResumeServiceTest, WsProtocolV2IT#resume_*.
   */
  private ResumeResult replayOrResync(Long channelId, long lastSeq) {
    throw new UnsupportedOperationException("TODO(human): P4-T09 replay or resync");
  }
}
