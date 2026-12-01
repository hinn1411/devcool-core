package com.devcool.adapters.out.realtime.redis;

import com.devcool.domain.chat.model.RealtimeEvent;

/**
 * What travels on {@code chat:ch:{id}}. {@code originNodeId} lets a node drop its own echo; {@code
 * originConnectionId} (null over REST) is only meaningful on that node (ADR-0006).
 */
public record BackplaneEnvelope(
    String originNodeId, String originConnectionId, RealtimeEvent event) {}
