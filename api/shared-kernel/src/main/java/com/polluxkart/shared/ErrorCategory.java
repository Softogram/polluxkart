package com.polluxkart.shared;

/**
 * The kind of failure. It decides the HTTP status now, and the gRPC status (gRPC is a way to call
 * another program over the network) once a service runs on its own server.
 */
public enum ErrorCategory {
  /** The request itself is wrong, such as a missing field. */
  INVALID_ARGUMENT,
  /** Nobody is signed in, or the session has ended. */
  UNAUTHENTICATED,
  /** Signed in, but not allowed to do this. */
  PERMISSION_DENIED,
  /** It does not exist, or it belongs to someone else. */
  NOT_FOUND,
  /** It exists already, such as a second review of one product. */
  ALREADY_EXISTS,
  /** The request is fine but cannot be done now, such as buying something sold out. */
  FAILED_PRECONDITION,
  /** Someone else changed it first, so reload and try again. */
  CONFLICT,
  /** Too many requests. */
  RESOURCE_EXHAUSTED,
  /** Something we depend on is down, so the same request may work later. */
  UNAVAILABLE,
  /** A bug: anything nobody expected. */
  INTERNAL
}
