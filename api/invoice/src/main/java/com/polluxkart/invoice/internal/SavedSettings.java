package com.polluxkart.invoice.internal;

/** Everything that is kept about the shop as a seller, of one moment. */
public record SavedSettings(TaxSettings.Saved typed, Signature signature) {

  /** An invoice can print all that it must about the shop. */
  public boolean complete() {
    return typed.settings().details() != null && signature.isThere();
  }
}
