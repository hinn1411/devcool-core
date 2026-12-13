package com.devcool.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.out.TicketPort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.model.User;
import com.devcool.domain.user.model.enums.UserStatus;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TicketServiceTest {

  private static final Long USER_ID = 7L;
  private static final String TICKET = "A".repeat(43);

  private static final String BASE64URL_32_BYTES = "^[A-Za-z0-9_-]{43}$";

  @Mock TicketPort ticketPort;
  @Mock UserPort userPort;
  @Mock PresencePort presencePort;
  @Mock RateLimitPort rateLimitPort;
  @InjectMocks TicketService service;

  @Test
  void issuesRandom43CharBase64UrlTicketWith30sTtl() {
    Ticket ticket = service.issue(USER_ID);

    assertThat(ticket.value()).matches(BASE64URL_32_BYTES);
    assertThat(ticket.ttl()).isEqualTo(Duration.ofSeconds(30));
    verify(ticketPort).store(ticket.value(), USER_ID, Duration.ofSeconds(30));
  }

  @Test
  void issuesADifferentTicketEachTime() {
    String first = service.issue(USER_ID).value();
    String second = service.issue(USER_ID).value();

    assertThat(first).isNotEqualTo(second);
    ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
    verify(ticketPort, times(2)).store(stored.capture(), eq(USER_ID), eq(Ticket.TTL));
    assertThat(stored.getAllValues()).containsExactly(first, second);
  }

  /** P4-T13 #5: over 20 issues a minute → 429 with the wait, nothing stored. */
  @Test
  void issueOverTheTicketBudget_isRateLimited_andStoresNothing() {
    when(rateLimitPort.tryAcquire(RateLimitPolicy.TICKET, "7"))
        .thenReturn(Optional.of(Duration.ofSeconds(3)));

    assertThatThrownBy(() -> service.issue(USER_ID))
        .isInstanceOfSatisfying(
            RateLimitedException.class,
            ex -> assertThat(ex.retryAfter()).isEqualTo(Duration.ofSeconds(3)));
    verifyNoInteractions(ticketPort, presencePort);
  }

  /** P4-T13 #5: a user already holding 10 live connections gets no 11th ticket. */
  @Test
  void issueAtTheConnectionCap_isRateLimited_andStoresNothing() {
    when(presencePort.countLive(USER_ID)).thenReturn(10L);

    assertThatThrownBy(() -> service.issue(USER_ID))
        .isInstanceOfSatisfying(
            RateLimitedException.class, ex -> assertThat(ex.retryAfter()).isPositive());
    verifyNoInteractions(ticketPort);
  }

  @Test
  void issueBelowTheConnectionCap_storesTheTicket() {
    when(presencePort.countLive(USER_ID)).thenReturn(9L);

    Ticket ticket = service.issue(USER_ID);

    verify(presencePort).countLive(USER_ID);
    verify(ticketPort).store(ticket.value(), USER_ID, Ticket.TTL);
  }

  /** The cheap per-user budget runs before the Valkey count. */
  @Test
  void issue_checksTheBudgetBeforeCountingConnections() {
    service.issue(USER_ID);

    InOrder order = inOrder(rateLimitPort, presencePort, ticketPort);
    order.verify(rateLimitPort).tryAcquire(RateLimitPolicy.TICKET, "7");
    order.verify(presencePort).countLive(USER_ID);
    order.verify(ticketPort).store(any(), eq(USER_ID), eq(Ticket.TTL));
  }

  @Test
  void redeemReturnsTheActiveIssuer() {
    when(ticketPort.take(TICKET)).thenReturn(Optional.of(USER_ID));
    when(userPort.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.ACTIVE)));

    assertThat(service.redeem(TICKET)).contains(USER_ID);
  }

  @Test
  void redeemOfUnknownTicketIsEmpty() {
    when(ticketPort.take(TICKET)).thenReturn(Optional.empty());

    assertThat(service.redeem(TICKET)).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
  void redeemOfInactiveIssuerIsEmpty(UserStatus status) {
    when(ticketPort.take(TICKET)).thenReturn(Optional.of(USER_ID));
    when(userPort.findById(USER_ID)).thenReturn(Optional.of(user(status)));

    assertThat(service.redeem(TICKET)).isEmpty();
  }

  @Test
  void redeemOfMissingIssuerIsEmpty() {
    when(ticketPort.take(TICKET)).thenReturn(Optional.of(USER_ID));
    when(userPort.findById(USER_ID)).thenReturn(Optional.empty());

    assertThat(service.redeem(TICKET)).isEmpty();
  }

  /** Malformed input never reaches Valkey. */
  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "  ",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", // 42
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", // 44
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA!" // 43, not base64url
      })
  void redeemOfMalformedTicketIsEmptyWithoutTouchingTheStore(String ticket) {
    assertThat(service.redeem(ticket)).isEmpty();
    verifyNoInteractions(ticketPort, userPort);
  }

  private static User user(UserStatus status) {
    return User.builder().id(USER_ID).status(status).build();
  }
}
