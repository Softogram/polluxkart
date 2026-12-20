package com.polluxkart.catalog.internal;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Which product of a list comes first. Two that are equal in this follow the newest first. */
public enum ListOrder {
  /** By the day on which shoppers saw it for the first time. */
  NEWEST,
  PRICE_ASC,
  PRICE_DESC,
  /** By the English name of the country where it was made, which the law wants for imported goods. */
  COUNTRY;

  /** As it stands in the address of a list. */
  @JsonValue
  public String inAddress() {
    return name().toLowerCase(Locale.ROOT);
  }
}
