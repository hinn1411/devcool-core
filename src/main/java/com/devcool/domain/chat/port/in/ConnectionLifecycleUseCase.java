package com.devcool.domain.chat.port.in;

import com.devcool.domain.chat.port.in.command.ConnectCommand;
import com.devcool.domain.chat.port.in.command.DisconnectCommand;

public interface ConnectionLifecycleUseCase {
  /** False: the user is at the connection cap; the caller closes the socket. */
  boolean connect(ConnectCommand command);

  void disconnect(DisconnectCommand command);
}
