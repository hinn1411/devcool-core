package com.devcool.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.auth.model.Ticket;
import com.devcool.domain.auth.port.out.TicketPort;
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
