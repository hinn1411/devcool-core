package com.devcool.application.service.chat;

import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.in.DeliverToLocalConnectionsUseCase;
import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.LocalEmitterPort;
import com.devcool.domain.member.port.out.MemberPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class DeliverToLocalConnectionsService implements DeliverToLocalConnectionsUseCase {

  private static final Logger log = LoggerFactory.getLogger(DeliverToLocalConnectionsService.class);

  private final ConnectionRegistryPort connectionRegistryPort;
  private final MemberPort memberPort;
  private final LocalEmitterPort localEmitterPort;
  private final LocalChannelSubscriptions localChannelSubscriptions;

  /**
   * Runs on the channel's backplane lane (P4-T08), on the sending node and on every listener, so
   * the sender's {@code afterCommit} thread and its DB connection never wait on socket writes.
   */
  @Override
  public void deliver(RealtimeEvent event, String originConnectionId) {
    Long channelId = event.channelId();
    try {
      Map<String, Long> recipients = recipients(channelId, originConnectionId);
      if (recipients.isEmpty()) {
        return;
      }
      // Fail closed: if this throws, nobody on this node gets the event; clients catch up by seq.
      Set<Long> members = memberPort.findMemberUserIds(channelId, Set.copyOf(recipients.values()));
      Set<Long> unsubscribed = new HashSet<>();
      recipients.forEach(
          (connectionId, userId) -> {
            if (members.contains(userId)) {
              send(connectionId, event);
            } else if (unsubscribed.add(userId)) {
              // Removed while a SUBSCRIBE was in flight (MemberManagementService): heal the
              // registry.
              localChannelSubscriptions.unsubscribeUser(userId, channelId);
            }
          });
    } catch (RuntimeException ex) {
      log.warn(
          "Delivery of {} in channel {} failed", event.getClass().getSimpleName(), channelId, ex);
    }
  }

  /** Local connections in the channel except the origin, mapped to their users. */
  private Map<String, Long> recipients(Long channelId, String originConnectionId) {
    Map<String, Long> recipients = new HashMap<>();
    for (String connectionId : connectionRegistryPort.getConnectionsByChannel(channelId)) {
      Long userId = connectionRegistryPort.getUserId(connectionId);
      // Null: the connection closed after the channel lookup.
      if (userId != null && !Objects.equals(originConnectionId, connectionId)) {
        recipients.put(connectionId, userId);
      }
    }
    return recipients;
  }

  /** One bad socket must not cost the other recipients their push. */
  private void send(String connectionId, RealtimeEvent event) {
    try {
      localEmitterPort.send(connectionId, event);
    } catch (RuntimeException ex) {
      log.warn(
          "Push of {} in channel {} to {} failed",
          event.getClass().getSimpleName(),
          event.channelId(),
          connectionId,
          ex);
    }
  }
}
