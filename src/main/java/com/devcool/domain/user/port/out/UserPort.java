package com.devcool.domain.user.port.out;

import com.devcool.domain.user.model.User;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface UserPort {
  Optional<User> findById(Long id);

  Optional<User> findByUsername(String username);

  List<User> findByIds(Collection<Long> ids);

  boolean existsByEmail(String email);

  Optional<User> findByEmail(String email);

  boolean existsByUsername(String username);

  Long save(User user); // create or update, return id

  boolean updatePassword(Long id, String newHash);

  // writes only LAST_LOGIN_TIME; returns false if no such user
  boolean updateLoginTime(Long id, Instant loginTime);

  // writes only LAST_SEEN_AT; returns false if no such user
  boolean updateLastSeen(Long id, Instant lastSeenAt);

  boolean remove(Long id);

  Set<Long> findExistingUserIds(Set<Long> userIds);
}
