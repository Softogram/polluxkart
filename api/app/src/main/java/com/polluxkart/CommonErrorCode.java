package com.polluxkart;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Failures that belong to no service in particular. Use one of these before inventing a new code. */
enum CommonErrorCode implements ErrorCode {
  VALIDATION_FAILED(ErrorCategory.INVALID_ARGUMENT, "Some fields are invalid"),
  MALFORMED_BODY(ErrorCategory.INVALID_ARGUMENT, "The body could not be read"),
  UNAUTHENTICATED(ErrorCategory.UNAUTHENTICATED, "Sign in first"),
  FORBIDDEN(ErrorCategory.PERMISSION_DENIED, "Not allowed"),
  TOTP_REQUIRED(ErrorCategory.PERMISSION_DENIED, "Enter the code from your authenticator app first"),
  CSRF_INVALID(ErrorCategory.PERMISSION_DENIED, "The security token is missing or out of date"),
  NOT_FOUND(ErrorCategory.NOT_FOUND, "Not found"),
  METHOD_NOT_ALLOWED(ErrorCategory.INVALID_ARGUMENT, "This address does not support that method"),
  NOT_ACCEPTABLE(ErrorCategory.INVALID_ARGUMENT, "The answer is not available in that format"),
  PAYLOAD_TOO_LARGE(ErrorCategory.INVALID_ARGUMENT, "The request is too large"),
  UNSUPPORTED_MEDIA_TYPE(ErrorCategory.INVALID_ARGUMENT, "The body is in an unsupported format"),
  CONCURRENT_UPDATE(ErrorCategory.CONFLICT, "Someone else changed this first"),
  RATE_LIMITED(ErrorCategory.RESOURCE_EXHAUSTED, "Too many requests"),
  SERVICE_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "Temporarily unavailable"),
  INTERNAL_ERROR(ErrorCategory.INTERNAL, "Something went wrong on our side");

  private final ErrorCategory category;
  private final String title;

  CommonErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
