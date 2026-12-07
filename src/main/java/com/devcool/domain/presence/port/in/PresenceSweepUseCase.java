package com.devcool.domain.presence.port.in;

/** Offline for users whose node died before announcing it (P4-T11). Never throws. */
public interface PresenceSweepUseCase {

  void sweep();
}
