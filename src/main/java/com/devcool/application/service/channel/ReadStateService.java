package com.devcool.application.service.channel;

import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.domain.channel.exception.ChannelNotFoundException;
import com.devcool.domain.channel.port.in.MarkChannelReadUseCase;
import com.devcool.domain.channel.port.in.command.MarkChannelReadCommand;
import com.devcool.domain.chat.model.ReadReceiptEvent;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.model.ReadMarker;
import com.devcool.domain.member.port.out.MemberPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/** One guarded UPDATE: no matched row means not a member (or no channel) → 404, no oracle. */
@Service
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the ports; they are shared stateless beans, not owned state")
public class ReadStateService implements MarkChannelReadUseCase {

  private static final Logger log = LoggerFactory.getLogger(ReadStateService.class);

  /** Bigger channels show "seen by N" on demand. */
  static final int RECEIPT_MAX_MEMBERS = 50;

  private final MemberPort memberPort;
  private final ChannelEventPublisher eventPublisher;
  private final RateLimitPort rateLimitPort;
  private final TransactionOperations transactions;

  public ReadStateService(
      MemberPort memberPort,
      ChannelEventPublisher eventPublisher,
      RateLimitPort rateLimitPort,
      TransactionOperations transactions) {
    this.memberPort = memberPort;
    this.eventPublisher = eventPublisher;
    this.rateLimitPort = rateLimitPort;
    this.transactions = transactions;
  }

  /** The budget is taken after commit: a slow Valkey must not hold the DB connection. */
  @Override
  public long markRead(MarkChannelReadCommand command) {
    ReadMarker marker = Objects.requireNonNull(transactions.execute(status -> advance(command)));
    if (marker.advanced() && receiptAllowed(command, marker)) {
      eventPublisher.publishAfterCommit(
          new ReadReceiptEvent(command.channelId(), command.userId(), marker.seq()),
          command.connectionId());
    }
    return marker.seq();
  }

  private ReadMarker advance(MarkChannelReadCommand command) {
    return memberPort
        .advanceLastReadSeq(command.channelId(), command.userId(), command.seq())
        .orElseThrow(
            () -> {
              log.warn(
                  "User {} marked channel {} read outside their channels",
                  command.userId(),
                  command.channelId());
              return new ChannelNotFoundException(command.channelId());
            });
  }

  /** ≤ 50 members (03 §9), then the budget; a throttled receipt is dropped. */
  private boolean receiptAllowed(MarkChannelReadCommand command, ReadMarker marker) {
    return marker.channelMembers() <= RECEIPT_MAX_MEMBERS
        && rateLimitPort
            .tryAcquire(RateLimitPolicy.READ_RECEIPT, command.userId() + ":" + command.channelId())
            .isEmpty();
  }
}
