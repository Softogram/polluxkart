package com.polluxkart.identity.api;

/** How a shopper shows that it is they who want to delete the account, and not somebody at their open browser (#167). */
public enum DeletionProof {
  /** With the password of the account. */
  PASSWORD,
  /** The account has none, so they sign in with Google again first. */
  SIGN_IN_AGAIN,
  /** The account has none, and this browser signed in just now. */
  NOTHING_MORE
}
