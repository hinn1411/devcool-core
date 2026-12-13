package com.devcool.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.devcool.application.service.channel.ChannelAuthorizer;
import com.devcool.application.service.chat.ChannelEventPublisher;
import com.devcool.application.service.chat.DeleteMessageService;
import com.devcool.application.service.chat.EditMessageService;
import com.devcool.application.service.chat.PingService;
import com.devcool.application.service.chat.ReactionService;
import com.devcool.application.service.chat.SendMessageService;
import com.devcool.application.service.presence.PresenceQueryService;
import com.devcool.domain.channel.port.out.ChannelPort;
import com.devcool.domain.chat.model.ClientMsgId;
import com.devcool.domain.chat.model.enums.ContentType;
import com.devcool.domain.chat.port.in.SaveMessageUseCase;
import com.devcool.domain.chat.port.in.command.DeleteMessageCommand;
import com.devcool.domain.chat.port.in.command.EditMessageCommand;
import com.devcool.domain.chat.port.in.command.ReactionCommand;
import com.devcool.domain.chat.port.in.command.SendMessageCommand;
import com.devcool.domain.chat.port.out.MessagePort;
import com.devcool.domain.chat.port.out.ReactionPort;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.RateLimitedException;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * P4-T13 Done when #2: over its budget, each use case throws {@link RateLimitedException} with the
 * wait before any membership check, DB read or publish. Allowed calls are covered by each service's
 * own test (a mocked port allows by default).
 */
class RateLimitedUseCasesTest {

  private static final long USER = 7L, CHANNEL = 42L, MESSAGE = 500L;
  private static final String CONNECTION = "conn-1";
  private static final Duration WAIT = Duration.ofMillis(1500);

  /** The use case under test plus every collaborator it must leave untouched. */
  private record Fixture(Runnable call, Object... collaborators) {}

  static Stream<Arguments> limitedUseCases() {
    return Stream.of(
        limited(
            "SEND",
            RateLimitPolicy.SEND,
            String.valueOf(USER),
            port -> {
              ChannelEventPublisher publisher = mock(ChannelEventPublisher.class);
              SaveMessageUseCase save = mock(SaveMessageUseCase.class);
              SendMessageService service = new SendMessageService(publisher, save, port);
              SendMessageCommand command =
                  new SendMessageCommand(
                      CONNECTION,
                      USER,
                      CHANNEL,
                      ContentType.TEXT,
                      "hi",
                      new ClientMsgId(UUID.randomUUID()));
              return new Fixture(() -> service.sendMessage(command, saved -> {}), publisher, save);
            }),
        limited(
            "EDIT",
            RateLimitPolicy.EDIT,
            String.valueOf(USER),
            port -> {
              MessagePort messages = mock(MessagePort.class);
              ChannelAuthorizer authorizer = mock(ChannelAuthorizer.class);
              ChannelEventPublisher publisher = mock(ChannelEventPublisher.class);
              EditMessageService service =
                  new EditMessageService(messages, authorizer, Clock.systemUTC(), publisher, port);
              EditMessageCommand command =
                  new EditMessageCommand(CONNECTION, USER, MESSAGE, "edited", 1);
              return new Fixture(() -> service.edit(command), messages, authorizer, publisher);
            }),
        limited(
            "DELETE",
            RateLimitPolicy.DELETE,
            String.valueOf(USER),
            port -> {
              MessagePort messages = mock(MessagePort.class);
              MemberPort members = mock(MemberPort.class);
              ChannelPort channels = mock(ChannelPort.class);
              ChannelEventPublisher publisher = mock(ChannelEventPublisher.class);
              DeleteMessageService service =
                  new DeleteMessageService(
                      messages, members, channels, Clock.systemUTC(), publisher, port);
              DeleteMessageCommand command = new DeleteMessageCommand(CONNECTION, USER, MESSAGE);
              return new Fixture(
                  () -> service.delete(command), messages, members, channels, publisher);
            }),
        limited("REACT", RateLimitPolicy.REACT, String.valueOf(USER), port -> reaction(port, true)),
        limited(
            "UNREACT shares the REACT budget",
            RateLimitPolicy.REACT,
            String.valueOf(USER),
            port -> reaction(port, false)),
        limited(
            "GET /presence",
            RateLimitPolicy.PRESENCE_QUERY,
            String.valueOf(USER),
            port -> {
              MemberPort members = mock(MemberPort.class);
              PresencePort presence = mock(PresencePort.class);
              UserPort users = mock(UserPort.class);
              PresenceQueryService service =
                  new PresenceQueryService(members, presence, users, port);
              return new Fixture(
                  () -> service.byUserIds(USER, List.of(8L, 9L)), members, presence, users);
            }),
        limited(
            "PING is per connection",
            RateLimitPolicy.PING,
            CONNECTION,
            port -> {
              PingService service = new PingService(port);
              return new Fixture(() -> service.ping(USER, CONNECTION));
            }));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("limitedUseCases")
  void overBudget_throwsRateLimitedWithTheWait_beforeAnyOtherWork(
      String name, RateLimitPolicy policy, String subject, Function<RateLimitPort, Fixture> build) {
    RateLimitPort port = mock(RateLimitPort.class);
    when(port.tryAcquire(policy, subject)).thenReturn(Optional.of(WAIT));
    Fixture fixture = build.apply(port);

    assertThatThrownBy(() -> fixture.call().run())
        .isInstanceOfSatisfying(
            RateLimitedException.class, ex -> assertThat(ex.retryAfter()).isEqualTo(WAIT));
    if (fixture.collaborators().length > 0) {
      verifyNoInteractions(fixture.collaborators());
    }
  }

  private static Fixture reaction(RateLimitPort port, boolean react) {
    ReactionPort reactions = mock(ReactionPort.class);
    MessagePort messages = mock(MessagePort.class);
    ChannelAuthorizer authorizer = mock(ChannelAuthorizer.class);
    ChannelEventPublisher publisher = mock(ChannelEventPublisher.class);
    ReactionService service =
        new ReactionService(reactions, messages, authorizer, Clock.systemUTC(), publisher, port);
    ReactionCommand command = new ReactionCommand(CONNECTION, USER, MESSAGE, "👍");
    Runnable call = react ? () -> service.react(command) : () -> service.unreact(command);
    return new Fixture(call, reactions, messages, authorizer, publisher);
  }

  private static Arguments limited(
      String name, RateLimitPolicy policy, String subject, Function<RateLimitPort, Fixture> build) {
    return Arguments.of(name, policy, subject, build);
  }
}
