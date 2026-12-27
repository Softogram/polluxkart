package com.polluxkart.identity.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** None of these may tell a stranger whether an address has an account. */
public enum IdentityErrorCode implements ErrorCode {
  INVALID_CREDENTIALS(ErrorCategory.UNAUTHENTICATED, "The email address or the password is wrong"),
  PASSWORD_TOO_COMMON(ErrorCategory.INVALID_ARGUMENT, "This password is easy to guess"),
  WRONG_PASSWORD(ErrorCategory.INVALID_ARGUMENT, "The password is wrong"),
  ADDRESS_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such address, or no longer"),
  TOO_MANY_ADDRESSES(ErrorCategory.FAILED_PRECONDITION, "There are as many addresses as allowed"),
  SESSION_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such session, or no longer"),
  WRONG_CURRENT_PASSWORD(ErrorCategory.INVALID_ARGUMENT, "This is not the current password"),
  WRONG_CODE(ErrorCategory.INVALID_ARGUMENT, "The code is wrong, too old or was used before"),
  AUTHENTICATOR_EXISTS(ErrorCategory.ALREADY_EXISTS, "An authenticator app is set up already"),
  GOOGLE_FAILED(ErrorCategory.UNAUTHENTICATED, "Signing in with Google did not work"),
  GOOGLE_EMAIL_UNCONFIRMED(
      ErrorCategory.FAILED_PRECONDITION, "Google has not confirmed the email address"),
  /** It tells that there is an account, but only somebody who has shown Google that they know the address. */
  GOOGLE_NOT_LINKED(
      ErrorCategory.ALREADY_EXISTS, "The address has an account that Google cannot open"),
  LINK_EXPIRED(ErrorCategory.FAILED_PRECONDITION, "The link is too old, was used before or is wrong"),
  /** Only for admins, who may know of every account. */
  ACCOUNT_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such account"),
  ACCOUNT_IS_ADMIN(
      ErrorCategory.FAILED_PRECONDITION, "An admin's account is changed only on the server"),
  /** Counted in the table, so a restart forgets nothing. The next day in India begins at midnight. */
  TOO_MANY_EXPORTS(ErrorCategory.RESOURCE_EXHAUSTED, "As many copies of the data today as allowed"),
  /** Whoever has no password shows that it is they by signing in with Google just before (#167). */
  SIGN_IN_AGAIN(ErrorCategory.FAILED_PRECONDITION, "Sign in again first, and then do this at once"),
  /** Their other request deleted it while this one was under way (#167). Every later one finds no session. */
  ACCOUNT_DELETED(ErrorCategory.UNAUTHENTICATED, "This account was deleted");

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
