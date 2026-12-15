package com.devcool.application.service.presence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.common.ServiceUnavailableException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.exception.InvalidPresenceQueryException;
import com.devcool.domain.presence.model.UserPresence;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.model.User;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** P4-T10 slice D: Done when #6 (service half). */
@ExtendWith(MockitoExtension.class)
class PresenceQueryServiceTest {

  private static final Long CALLER = 1L;
  private static final Instant SEEN = Instant.parse("2026-12-04T10:00:00Z");

  @Mock private MemberPort memberPort;
  @Mock private PresencePort presencePort;
  @Mock private UserPort userPort;
  @Mock private RateLimitPort rateLimitPort;
  @InjectMocks private PresenceQueryService service;

  @Test
  void returnsOnlineAndLastSeenForCoMembersOnly_inRequestOrder() {
    when(memberPort.findCoMemberIds(CALLER, Set.of(3L, 2L, 4L))).thenReturn(Set.of(2L, 3L));
    when(presencePort.findOnline(Set.of(2L, 3L))).thenReturn(Set.of(2L));
    when(userPort.findByIds(any())).thenReturn(List.of(user(2L, null), user(3L, SEEN)));

    List<UserPresence> result = service.byUserIds(CALLER, List.of(3L, 2L, 4L));

    assertThat(result)
        .containsExactly(new UserPresence(3L, false, SEEN), new UserPresence(2L, true, null));
  }

  @Test
  void noCoMembers_returnsEmptyWithoutReadingPresence() {
    when(memberPort.findCoMemberIds(CALLER, Set.of(9L))).thenReturn(Set.of());

    assertThat(service.byUserIds(CALLER, List.of(9L))).isEmpty();
    verifyNoInteractions(presencePort, userPort);
  }

  @Test
  void duplicateIds_areAskedAndAnsweredOnce() {
    when(memberPort.findCoMemberIds(CALLER, Set.of(2L))).thenReturn(Set.of(2L));
    when(presencePort.findOnline(Set.of(2L))).thenReturn(Set.of());
    when(userPort.findByIds(any())).thenReturn(List.of(user(2L, SEEN)));

    assertThat(service.byUserIds(CALLER, List.of(2L, 2L)))
        .containsExactly(new UserPresence(2L, false, SEEN));
  }

  @Test
  void emptyIds_areRejected() {
    assertThatThrownBy(() -> service.byUserIds(CALLER, List.of()))
        .isInstanceOf(InvalidPresenceQueryException.class);
    verifyNoInteractions(memberPort, presencePort, userPort);
  }

  @Test
  void missingIds_areRejected() {
    assertThatThrownBy(() -> service.byUserIds(CALLER, null))
        .isInstanceOf(InvalidPresenceQueryException.class);
  }

  @Test
  void moreThan20Ids_areRejected() {
    assertThatThrownBy(() -> service.byUserIds(CALLER, ids(21)))
        .isInstanceOf(InvalidPresenceQueryException.class);
    verifyNoInteractions(memberPort, presencePort, userPort);
  }

  @Test
  void exactly20Ids_areAccepted() {
    when(memberPort.findCoMemberIds(anyLong(), any())).thenReturn(Set.of());

    assertThat(service.byUserIds(CALLER, ids(20))).isEmpty();
  }

  @Test
  void valkeyDown_failsAsServiceUnavailable() {
    when(memberPort.findCoMemberIds(CALLER, Set.of(2L))).thenReturn(Set.of(2L));
    when(presencePort.findOnline(any())).thenThrow(new ServiceUnavailableException("down", null));

    assertThatThrownBy(() -> service.byUserIds(CALLER, List.of(2L)))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  private static List<Long> ids(int count) {
    return new ArrayList<>(LongStream.rangeClosed(1, count).boxed().toList());
  }

  private static User user(Long id, Instant lastSeenAt) {
    return User.builder().id(id).lastSeenAt(lastSeenAt).build();
  }
}
