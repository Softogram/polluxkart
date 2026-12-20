package com.polluxkart.identity.api;

/** What a browser sends to show that it is signed in. Whoever has it is that person, so it prints as a mask. */
public record SessionToken(String value) {

  /** A browser accepts a name like this only from us, and not from a page on a subdomain. */
  public static final String COOKIE = "__Host-pk_session";

  @Override
  public String toString() {
    return "[session]";
  }
}
