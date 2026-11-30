package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.out.ConnectionRegistryPort;
import com.devcool.domain.chat.port.out.LocalEmitterPort;
import com.devcool.domain.member.port.out.MemberPort;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** P4-T07: local delivery re-checks membership, so the registry is not the only push-side authz. */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class DeliverToLocalConnectionsServiceTest {

  private static final long CHANNEL = 42L;
  private static final long SENDER = 1L;
  private static final long MEMBER = 2L;
  private static final long REMOVED = 3L;
  private static final RealtimeEvent EVENT =
      new MessageDeletedEvent(CHANNEL, 500L, 9L, Instant.parse("2026-11-26T10:00:00Z"));

  /** connection id → user id, as the registry holds them. */
  private static final Map<String, Long> CONNECTIONS =
      Map.of("c-sender", SENDER, "c-member", MEMBER, "c-member-2", MEMBER, "c-removed", REMOVED);

  @Mock private ConnectionRegistryPort registry;
  @Mock private MemberPort memberPort;
  @Mock private LocalEmitterPort emitter;
  @Mock private LocalChannelSubscriptions subscriptions;

  private DeliverToLocalConnectionsService service;

  @BeforeEach
  void setUp() {
    service = new DeliverToLocalConnectionsService(registry, memberPort, emitter, subscriptions);
    lenient()
        .when(registry.getUserId(any()))
        .thenAnswer(inv -> CONNECTIONS.get(inv.getArgument(0)));
  }

  @Test
  void pushesOnlyToMembers_skipsOrigin_unsubscribesRemovedUser() {
    when(registry.getConnectionsByChannel(CHANNEL)).thenReturn(CONNECTIONS.keySet());
    when(memberPort.findMemberUserIds(eq(CHANNEL), anySet())).thenReturn(Set.of(SENDER, MEMBER));

    service.deliver(EVENT, "c-sender");

    verify(emitter).send("c-member", EVENT);
    verify(emitter).send("c-member-2", EVENT);
    verify(emitter, never()).send(eq("c-sender"), any());
    verify(emitter, never()).send(eq("c-removed"), any());
    verify(subscriptions).unsubscribeUser(REMOVED, CHANNEL);
    verify(subscriptions, never()).unsubscribeUser(eq(MEMBER), anyLong());
  }

  @Test
  void queriesMembershipOncePerEvent_withDistinctUserIds() {
    when(registry.getConnectionsByChannel(CHANNEL)).thenReturn(CONNECTIONS.keySet());
    when(memberPort.findMemberUserIds(eq(CHANNEL), anySet())).thenReturn(Set.of(MEMBER));

    service.deliver(EVENT, null);

    verify(memberPort, times(1)).findMemberUserIds(eq(CHANNEL), anySet());
    verify(memberPort).findMemberUserIds(CHANNEL, Set.of(SENDER, MEMBER, REMOVED));
  }

  @Test
  void failingSend_doesNotStopDeliveryToTheOtherConnections() {
    when(registry.getConnectionsByChannel(CHANNEL)).thenReturn(CONNECTIONS.keySet());
    when(memberPort.findMemberUserIds(eq(CHANNEL), anySet())).thenReturn(Set.of(MEMBER));
    doThrow(new IllegalStateException("socket gone")).when(emitter).send(any(), any());

    assertThatCode(() -> service.deliver(EVENT, "c-sender")).doesNotThrowAnyException();

    verify(emitter).send("c-member", EVENT);
    verify(emitter).send("c-member-2", EVENT);
  }

  @Test
  void noLocalConnections_noMembershipQuery() {
    when(registry.getConnectionsByChannel(CHANNEL)).thenReturn(Set.of());

    service.deliver(EVENT, null);

    verifyNoInteractions(memberPort, emitter);
  }

  @Test
  void membershipQueryFails_pushesNothing_logsWarn_doesNotThrow(CapturedOutput output) {
    when(registry.getConnectionsByChannel(CHANNEL)).thenReturn(CONNECTIONS.keySet());
    when(memberPort.findMemberUserIds(eq(CHANNEL), anySet()))
        .thenThrow(new IllegalStateException("db down"));

    assertThatCode(() -> service.deliver(EVENT, "c-sender")).doesNotThrowAnyException();

    verifyNoInteractions(emitter);
    assertThat(output).contains("WARN").contains("channel " + CHANNEL);
  }
}
