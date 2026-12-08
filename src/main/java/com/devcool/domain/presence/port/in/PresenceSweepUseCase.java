package com.devcool.domain.presence.port.in;

/** Announces offline for users whose node died. Never throws. */
public interface PresenceSweepUseCase {

  void sweep();
}
