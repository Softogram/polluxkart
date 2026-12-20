package com.polluxkart.catalog.internal;

import com.polluxkart.shared.ServiceException;
import java.text.Normalizer;
import java.util.Locale;

/** Makes a part of a web address from a name: "Phones &amp; Tablets" becomes "phones-tablets". */
final class Slugs {

  private Slugs() {}

  static String of(String name) {
    String slug =
        Normalizer.normalize(name, Normalizer.Form.NFKD)
            // The accents, which stand behind their letters now.
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
    if (slug.isEmpty()) {
      throw new ServiceException(
          CatalogErrorCode.NAME_WITHOUT_LETTERS, "nothing is left for a web address");
    }
    return slug;
  }
}
