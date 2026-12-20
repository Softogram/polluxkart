package com.polluxkart.identity.api;

import com.polluxkart.shared.EmailAddress;

/** For the command that somebody runs on the server. No web address leads here, and a test refuses one. */
public interface AdminsApi {

  /**
   * Makes an admin of whoever has the account with this address, and signs them out everywhere. Nobody
   * gets a password: they go on with their own.
   */
  AdminOutcome makeAdmin(EmailAddress email);
}
