package com.devcool.adapters.out.scheduling;

import com.devcool.domain.presence.port.out.DelayedTaskPort;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Node-local delayed tasks; each runs on its own virtual thread when due. */
@Component
public class VirtualThreadDelayedTaskAdapter implements DelayedTaskPort, AutoCloseable {

  @Override
  public void schedule(Duration delay, Runnable task) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void close() {}
}
