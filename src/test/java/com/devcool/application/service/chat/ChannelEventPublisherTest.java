package com.devcool.application.service.chat;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.devcool.domain.chat.model.MessageDeletedEvent;
import com.devcool.domain.chat.model.RealtimeEvent;
import com.devcool.domain.chat.port.out.RealtimeBackplanePort;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** P4-T07: publish to the backplane once after commit, nothing on rollback. */
@ExtendWith(MockitoExtension.class)
class ChannelEventPublisherTest {

  private static final RealtimeEvent EVENT =
      new MessageDeletedEvent(42L, 500L, 9L, Instant.parse("2026-11-26T10:00:00Z"));

  @Mock private RealtimeBackplanePort backplane;

  private ChannelEventPublisher publisher;

  @BeforeEach
  void setUp() {
    publisher = new ChannelEventPublisher(backplane);
  }

  @AfterEach
  void clearSynchronization() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void noTransaction_publishesOnceRightAway_withTheActorsConnection() {
    publisher.publishAfterCommit(EVENT, "a");

    verify(backplane).publish(EVENT, "a");
    verifyNoMoreInteractions(backplane);
  }

  @Test
  void restCall_publishesWithNullOrigin() {
    publisher.publishAfterCommit(EVENT, null);

    verify(backplane).publish(EVENT, null);
  }

  @Test
  void insideATransaction_publishesNothingUntilItCommits_thenOnce() {
    TransactionSynchronizationManager.initSynchronization();
    publisher.publishAfterCommit(EVENT, "a");

    verifyNoInteractions(backplane);

    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);

    verify(backplane).publish(EVENT, "a");
    verifyNoMoreInteractions(backplane);
  }

  @Test
  void rolledBackTransaction_publishesNothing() {
    TransactionSynchronizationManager.initSynchronization();
    publisher.publishAfterCommit(EVENT, "a");

    TransactionSynchronizationManager.getSynchronizations()
        .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

    verifyNoInteractions(backplane);
  }

  @Test
  void failingBackplane_isLoggedNotThrown() {
    doThrow(new IllegalStateException("down")).when(backplane).publish(any(), any());

    assertThatCode(() -> publisher.publishAfterCommit(EVENT, "a")).doesNotThrowAnyException();
    verify(backplane).publish(EVENT, "a");
  }
}
