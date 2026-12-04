package com.devcool.application.service.presence;

import com.devcool.domain.member.port.out.MemberPort;
import com.devcool.domain.presence.model.UserPresence;
import com.devcool.domain.presence.port.in.GetPresenceQuery;
import com.devcool.domain.presence.port.out.PresencePort;
import com.devcool.domain.user.port.out.UserPort;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Presence pull, co-members only (03 §7, P4-T10). */
@Service
@RequiredArgsConstructor
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects shared singleton beans; they are not owned state")
public class PresenceQueryService implements GetPresenceQuery {

  private final MemberPort memberPort;
  private final PresencePort presencePort;
  private final UserPort userPort;

  @Override
  public List<UserPresence> byUserIds(Long callerId, List<Long> userIds) {
    throw new UnsupportedOperationException();
  }
}
