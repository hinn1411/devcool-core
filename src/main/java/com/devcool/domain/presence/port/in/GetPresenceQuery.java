package com.devcool.domain.presence.port.in;

import com.devcool.domain.presence.model.UserPresence;
import java.util.List;

/** Pull for channels too big for presence push (03 §7). */
public interface GetPresenceQuery {

  /**
   * Presence of the requested users who share at least one channel with the caller; the others are
   * omitted, not rejected, so the answer never reveals who exists.
   *
   * @throws com.devcool.domain.presence.exception.InvalidPresenceQueryException for 0 or more than
   *     100 ids
   */
  List<UserPresence> byUserIds(Long callerId, List<Long> userIds);
}
