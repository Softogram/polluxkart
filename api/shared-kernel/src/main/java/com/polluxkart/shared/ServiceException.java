package com.polluxkart.shared;

import java.util.Objects;

/** The only exception that may leave a service. Its message is for our logs and never reaches a client. */
public class ServiceException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient ErrorCode errorCode;

  public ServiceException(ErrorCode errorCode, String logMessage) {
    this(errorCode, logMessage, null);
  }

  public ServiceException(ErrorCode errorCode, String logMessage, Throwable cause) {
    super(logMessage, cause);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
  }

  public ErrorCode errorCode() {
    return errorCode;
  }
}
