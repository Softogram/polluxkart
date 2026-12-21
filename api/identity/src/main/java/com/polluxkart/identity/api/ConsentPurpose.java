package com.polluxkart.identity.api;

/** What a shopper's "yes" is for. The names are kept for years in the records, so they never change. */
public enum ConsentPurpose {
  /** The terms of the shop and its privacy policy, which every account agreed to when it was made. */
  TERMS_AND_PRIVACY,
  /** Offers and news by email. Only after the shopper asked for them, and they can stop them at any time. */
  MARKETING_EMAILS
}
