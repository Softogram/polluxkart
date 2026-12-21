package com.polluxkart.identity.internal;

/** Which wording of the shop's terms and privacy policy stands now. */
final class TermsAndPrivacy {

  /**
   * The name of the texts that a new account agrees to, kept with each record of consent. It is "draft" until
   * the texts exist (#170), and then the day they take effect, such as 2027-01-15, changed in the same pull
   * request as the pages.
   *
   * <p>A change after the launch also needs the screen that asks every shopper to accept the new version at
   * their next sign-in (decisions.md, "Consents and the marketing preference"). Until then there is only one
   * version, so that screen does not exist yet.
   */
  static final String VERSION = "draft";

  private TermsAndPrivacy() {}
}
