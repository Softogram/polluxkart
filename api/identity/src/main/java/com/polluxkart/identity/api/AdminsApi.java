package com.polluxkart.identity.api;

import com.polluxkart.shared.EmailAddress;

/** For the commands that somebody runs on the server. No web address leads here, and a test refuses one. */
public interface AdminsApi {

  /**
   * Makes an admin of whoever has the account with this address, and signs them out everywhere. Nobody
   * gets a password: they go on with their own.
   */
  AdminOutcome makeAdmin(EmailAddress email);

  /**
   * Takes the right to the admin area away, also from a disabled account. They are signed out everywhere,
   * and their app for codes is forgotten: if they ever become an admin again, they set up a new one.
   */
  AdminOutcome removeAdmin(EmailAddress email);

  /**
   * For an admin who lost their phone, or whose app somebody else set up. They are signed out everywhere,
   * and set up an app when they sign in again. Until then, the password alone protects their account.
   */
  AdminOutcome forgetAuthenticator(EmailAddress email);
}
