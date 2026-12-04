package com.devcool.adapters.out.persistence.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcool.adapters.out.persistence.user.entity.UserEntity;
import com.devcool.adapters.out.persistence.user.mapper.UserMapperImpl;
import com.devcool.domain.user.model.enums.Role;
import com.devcool.domain.user.model.enums.UserStatus;
import com.devcool.domain.user.port.out.UserPort;
import com.devcool.support.AbstractJpaIT;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;

/** P4-T10 slice C: Done when #3 (last_seen_at persisted) on real Postgres. */
@Import({UserAdapter.class, UserMapperImpl.class})
class UserAdapterIT extends AbstractJpaIT {

  private static final Instant SEEN = Instant.parse("2026-12-04T10:00:00Z");

  @Autowired UserPort users;
  @Autowired TestEntityManager em;

  @Test
  void updateLastSeen_persistsTheInstant() {
    Long id = user().getId();

    assertThat(users.updateLastSeen(id, SEEN)).isTrue();
    em.clear();

    assertThat(users.findById(id)).get().extracting("lastSeenAt").isEqualTo(SEEN);
  }

  @Test
  void updateLastSeen_unknownUser_matchesNoRow() {
    assertThat(users.updateLastSeen(Long.MAX_VALUE, SEEN)).isFalse();
  }

  private UserEntity user() {
    UserEntity user = new UserEntity();
    String unique = UUID.randomUUID().toString().substring(0, 8);
    user.setUsername("u-" + unique);
    user.setEmail(unique + "@test.dev");
    user.setName("User " + unique);
    user.setRole(Role.USER);
    user.setStatus(UserStatus.ACTIVE);
    return em.persistAndFlush(user);
  }
}
