package com.devcool.application.service.presence;

import com.devcool.application.service.RateLimits;
import com.devcool.domain.common.RateLimitPolicy;
import com.devcool.domain.common.port.out.RateLimitPort;
import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.exception.InvalidPresenceQueryException;
import com.devcool.domain.presence.model.UserPresence;
import com.devcool.domain.presence.port.in.GetPresenceQuery;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.model.User;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Presence pull, co-members only (03 §7, P4-T10). */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PresenceQueryService implements GetPresenceQuery {

  /** Counted before de-duplication. */
  static final int MAX_IDS = 20;

  private final MemberPort memberPort;
  private final PresencePort presencePort;
  private final UserPort userPort;
  private final RateLimitPort rateLimitPort;

  @Override
  @Transactional(readOnly = true)
  public List<UserPresence> byUserIds(Long callerId, List<Long> userIds) {
    RateLimits.acquire(rateLimitPort, RateLimitPolicy.PRESENCE_QUERY, callerId);
    if (userIds == null || userIds.isEmpty() || userIds.size() > MAX_IDS) {
      throw new InvalidPresenceQueryException("userIds must hold 1 to " + MAX_IDS + " ids");
    }
    Set<Long> requested = new LinkedHashSet<>(userIds);
    Set<Long> visible = memberPort.findCoMemberIds(callerId, requested);
    if (visible.isEmpty()) {
      return List.of();
    }
    Set<Long> online = presencePort.findOnline(visible);
    Map<Long, Instant> lastSeen = new HashMap<>();
    for (User user : userPort.findByIds(visible)) {
      lastSeen.put(user.getId(), user.getLastSeenAt());
    }
    return requested.stream()
        .filter(visible::contains)
        .map(id -> new UserPresence(id, online.contains(id), lastSeen.get(id)))
        .toList();
  }
}
