package com.devcool.adapters.in.websocket.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.domain.auth.port.in.RedeemTicketUseCase;
import com.devcool.domain.common.ServiceUnavailableException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.WebSocketHandler;

@ExtendWith(MockitoExtension.class)
class AuthHandshakeInterceptorTest {

  @Mock RedeemTicketUseCase redeemTicket;
  @Mock WebSocketHandler wsHandler;
  @InjectMocks AuthHandshakeInterceptor interceptor;

  private MockHttpServletRequest servletRequest;
  private MockHttpServletResponse servletResponse;
  private final Map<String, Object> attributes = new HashMap<>();

  @BeforeEach
  void setUp() {
    servletRequest = new MockHttpServletRequest("GET", "/ws");
    servletResponse = new MockHttpServletResponse();
  }

  @Test
  void validTicketBindsTheIssuerToTheSession() {
    withTicket("good");
    when(redeemTicket.redeem("good")).thenReturn(Optional.of(7L));

    assertThat(handshake()).isTrue();
    assertThat(attributes).containsEntry(AuthHandshakeInterceptor.ATTR_USER_ID, 7L);
  }

  @Test
  void missingTicketIsRejectedWith401() {
    assertThat(handshake()).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(401);
    assertThat(attributes).isEmpty();
    verifyNoInteractions(redeemTicket);
  }

  @Test
  void unknownOrUsedTicketIsRejectedWith401() {
    withTicket("used");
    when(redeemTicket.redeem("used")).thenReturn(Optional.empty());

    assertThat(handshake()).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(401);
    assertThat(attributes).isEmpty();
  }

  @Test
  void storeOutageIsRejectedWith503() {
    withTicket("any");
    when(redeemTicket.redeem("any")).thenThrow(new ServiceUnavailableException("down"));

    assertThat(handshake()).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(503);
    assertThat(attributes).isEmpty();
  }

  private void withTicket(String ticket) {
    servletRequest.setQueryString("ticket=" + ticket);
    servletRequest.setParameter("ticket", ticket);
  }

  private boolean handshake() {
    return interceptor.beforeHandshake(
        new ServletServerHttpRequest(servletRequest),
        new ServletServerHttpResponse(servletResponse),
        wsHandler,
        attributes);
  }
}
