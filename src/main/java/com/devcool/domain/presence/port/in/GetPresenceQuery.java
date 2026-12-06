package com.devcool.domain.presence.port.in;

import com.devcool.domain.presence.model.UserPresence;
import java.util.List;

/** Presence pull for channels too big for push (03 §7). */
public interface GetPresenceQuery {

  /**
   * Only users sharing a channel with the caller; others are omitted, not rejected.
   *
   * @throws com.devcool.domain.presence.exception.InvalidPresenceQueryException for 0 or > 20 ids
   */
  List<UserPresence> byUserIds(Long callerId, List<Long> userIds);
}
