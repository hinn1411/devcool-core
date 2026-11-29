package com.devcool.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ValkeyStartupCheckTest {

  @Mock RedisConnectionFactory connectionFactory;
  @Mock RedisConnection connection;

  @Test
  void logsReachable_andClosesTheConnection_whenPingAnswers(CapturedOutput output) {
    when(connectionFactory.getConnection()).thenReturn(connection);
    when(connection.ping()).thenReturn("PONG");

    new ValkeyStartupCheck(connectionFactory).run(new DefaultApplicationArguments());

    assertThat(output).contains("Valkey reachable");
    verify(connection).close();
  }

  @Test
  void logsAWarning_andDoesNotThrow_whenValkeyIsUnreachable(CapturedOutput output) {
    when(connectionFactory.getConnection())
        .thenThrow(new RedisConnectionFailureException("Unable to connect to localhost:6379"));

    assertThatCode(
            () -> new ValkeyStartupCheck(connectionFactory).run(new DefaultApplicationArguments()))
        .doesNotThrowAnyException();

    assertThat(output).contains("Valkey unreachable").contains("localhost:6379");
  }
}
