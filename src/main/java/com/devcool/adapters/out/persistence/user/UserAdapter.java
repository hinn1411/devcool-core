package com.devcool.adapters.out.persistence.user;

import com.devcool.adapters.out.persistence.user.entity.UserEntity;
import com.devcool.adapters.out.persistence.user.mapper.UserMapper;
import com.devcool.adapters.out.persistence.user.repository.UserRepository;
import com.devcool.domain.user.model.User;
import com.devcool.domain.user.port.out.UserPort;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@AllArgsConstructor
public class UserAdapter implements UserPort {

  private final UserRepository repo;
  private final UserMapper mapper;

  @Override
  public Optional<User> findById(Long id) {
    return repo.findById(id).map(mapper::toDomain);
  }

  @Override
  public Optional<User> findByUsername(String username) {
    return repo.findByUsername(username).map(mapper::toDomain);
  }

  @Override
  public List<User> findByIds(Collection<Long> ids) {
    if (Objects.isNull(ids) || ids.isEmpty()) {
      return List.of();
    }
    return repo.findByIdIn(ids).stream().map(mapper::toDomain).toList();
  }

  @Override
  public boolean existsByEmail(String email) {
    return repo.existsByEmail(email);
  }

  @Override
  public Optional<User> findByEmail(String email) {
    return repo.findByEmail(email).map(mapper::toDomain);
  }

  @Override
  public boolean existsByUsername(String username) {
    return repo.existsByUsername(username);
  }

  @Override
  public Long save(User user) {
    UserEntity saved = repo.save(mapper.toEntity(user));
    return saved.getId();
  }

  @Override
  public boolean updatePassword(Long id, String newHash) {
    return repo.updatePassword(id, newHash) > 0;
  }

  @Override
  public boolean updateLoginTime(Long id, Instant loginTime) {
    return repo.updateLastLoginTime(id, loginTime) > 0;
  }

  @Override
  public boolean updateLastSeen(Long id, Instant lastSeenAt) {
    return repo.updateLastSeenAt(id, lastSeenAt) > 0;
  }

  @Override
  public boolean remove(Long id) {
    return false;
  }

  @Override
  public Set<Long> findExistingUserIds(Set<Long> userIds) {
    return repo.findExistingIds(userIds);
  }
}
