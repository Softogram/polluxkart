package com.polluxkart.identity.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** None of these may tell a stranger whether an address has an account. */
enum IdentityErrorCode implements ErrorCode {
  INVALID_CREDENTIALS(ErrorCategory.UNAUTHENTICATED, "The email address or the password is wrong"),
  PASSWORD_TOO_COMMON(ErrorCategory.INVALID_ARGUMENT, "This password is easy to guess"),
  WRONG_PASSWORD(ErrorCategory.INVALID_ARGUMENT, "The password is wrong"),
  SESSION_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such session, or no longer"),
  WRONG_CURRENT_PASSWORD(ErrorCategory.INVALID_ARGUMENT, "This is not the current password"),
  LINK_EXPIRED(ErrorCategory.FAILED_PRECONDITION, "The link is too old, was used before or is wrong");

  private final ErrorCategory category;
  private final String title;

  IdentityErrorCode(ErrorCategory category, String title) {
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
