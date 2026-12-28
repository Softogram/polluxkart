package com.polluxkart.invoice.internal;

import org.jspecify.annotations.Nullable;

/** Everything that is kept about the shop as a seller, of one moment. */
public record SavedSettings(TaxSettings.Saved typed, Signature signature, Contact.Saved contact) {

  /** An invoice can print all that it must about the shop. */
  public boolean complete() {
    return complete(typed.settings(), signature);
  }

  /** The same for what a transaction holds: the typed details and the signature, which are kept apart. */
  static boolean complete(TaxSettings settings, Signature signature) {
    return settings.details() != null && signature.isThere();
  }

  /**
   * What every page for shoppers shows about the seller (#171), or null while a part of it is missing, so that no page
   * ever shows half a seller. It needs no signature.
   */
  public @Nullable ShownSeller shown() {
    TaxSettings.Details details = typed.settings().details();
    Contact reached = contact.contact();
    if (details == null || reached == null) {
      return null;
    }
    return new ShownSeller(typed.settings().state(), details, reached);
  }
}
