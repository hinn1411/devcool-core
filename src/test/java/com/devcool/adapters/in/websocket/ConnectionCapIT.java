package com.devcool.adapters.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.support.AbstractWsIT;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.socket.CloseStatus;

/**
 * P4-T13b #4: the 10-connection cap holds at connect, not only at ticket issue. Tickets minted
 * while the user had no socket would each pass the issue-time check.
 */
class ConnectionCapIT extends AbstractWsIT {

  private static final int CAP = 10;

  @Autowired PresencePort presence;

  @Test
  void eleventhSocket_isClosed1008_andTheOthersStayOpen() throws Exception {
    Account alice = signUp("cap");
    List<String> tickets = new ArrayList<>();
    for (int i = 0; i <= CAP; i++) {
      tickets.add(issueTicket(alice)); // all minted at 0 live: the issue-time check passes each
    }
    List<Client> open = new ArrayList<>();
    for (int i = 0; i < CAP; i++) {
      open.add(connectWithTicket(tickets.get(i)));
    }

    Client eleventh = connectWithTicket(tickets.get(CAP));

    await().atMost(TIMEOUT).until(eleventh.closed()::isDone);
    assertThat(eleventh.closed().get().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    assertThat(open).allSatisfy(c -> assertThat(c.session().isOpen()).isTrue());
    assertThat(presence.countLive(alice.id())).isEqualTo(CAP);
  }

  @Test
  void closingOneSocket_freesASlot() throws Exception {
    Account bob = signUp("cap");
    List<String> tickets = new ArrayList<>();
    for (int i = 0; i <= CAP; i++) {
      tickets.add(issueTicket(bob));
    }
    List<Client> open = new ArrayList<>();
    for (int i = 0; i < CAP; i++) {
      open.add(connectWithTicket(tickets.get(i)));
    }

    open.getFirst().session().close();
    await().atMost(TIMEOUT).until(() -> presence.countLive(bob.id()) == CAP - 1);
    Client replacement = connectWithTicket(tickets.get(CAP));

    await().atMost(TIMEOUT).until(() -> presence.countLive(bob.id()) == CAP);
    assertThat(replacement.closed()).isNotDone();
  }
}
