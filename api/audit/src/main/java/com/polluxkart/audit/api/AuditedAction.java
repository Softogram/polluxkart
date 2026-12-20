package com.polluxkart.audit.api;

/**
 * Everything that is written down. A feature adds its own here. The name is kept for years, so it never
 * changes. It begins with what the action was done to, which the subject of the entry names.
 */
public enum AuditedAction {
  /** By somebody who is signed in and knows the old one. */
  USER_PASSWORD_CHANGED,
  /** With a link by email. */
  USER_PASSWORD_RESET,
  /** From now on somebody can open the account with Google. */
  USER_LINKED_TO_GOOGLE,
  /** One device or all others were signed out from another one. */
  USER_DEVICES_SIGNED_OUT,
  /** Their phone shows the codes from now on. */
  USER_AUTHENTICATOR_SET_UP,
  /** They lost their phone, and set up another one when they sign in. */
  USER_AUTHENTICATOR_REMOVED,
  /** Too many wrong codes, by somebody who knows the password. */
  USER_CODES_BLOCKED,
  /** Their role changed, and from now on they may use the admin area. */
  USER_MADE_ADMIN,
  /** Too many wrong passwords. Without a subject, the address has no account. */
  USER_SIGN_IN_BLOCKED
}
