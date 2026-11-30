package com.devcool.adapters.out.realtime.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Optional;

/**
 * JSON wire format {@code {"v":1,"originNodeId","originConnectionId","type","event"}}. During a
 * rolling deploy a node may receive a type it doesn't know: that event is dropped, not thrown.
 */
@SuppressFBWarnings(
    value = "EI_EXPOSE_REP2",
    justification = "Spring injects the shared ObjectMapper; not owned state")
public class BackplaneEnvelopeCodec {

  private final ObjectMapper objectMapper;

  public BackplaneEnvelopeCodec(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public String encode(BackplaneEnvelope envelope) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }

  /** Empty for malformed JSON, an unknown version or an unknown event type. */
  public Optional<BackplaneEnvelope> decode(String json) {
    throw new UnsupportedOperationException("P4-T08 Red");
  }
}
