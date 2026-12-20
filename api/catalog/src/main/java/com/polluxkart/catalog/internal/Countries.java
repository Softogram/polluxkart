package com.polluxkart.catalog.internal;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** The countries of the world, as the two letters of ISO 3166. */
public final class Countries {

  /** By their English names, because shoppers read those: KR comes after NO. */
  public static final List<String> BY_NAME =
      Stream.of(Locale.getISOCountries())
          .sorted(Comparator.comparing(Countries::name, Collator.getInstance(Locale.ENGLISH)))
          .toList();

  private Countries() {}

  private static String name(String code) {
    return Locale.of("", code).getDisplayCountry(Locale.ENGLISH);
  }
}
