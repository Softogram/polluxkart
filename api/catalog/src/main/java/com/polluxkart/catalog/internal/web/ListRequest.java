package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Filters;
import com.polluxkart.catalog.internal.ListOrder;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.Tidy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What stands behind the question mark in the address of a list. The website uses the same names in the
 * addresses of its pages. All of it may be missing.
 *
 * @param spec a specification and its value, such as "colour:Blue"
 * @param sort without it, the newest comes first, and in a search the best match
 * @param page counts from 1
 */
record ListRequest(
    @Nullable @Size(max = 50) List<@Size(max = 100) String> brand,
    @Nullable @Size(max = 50) List<@Size(max = 100) String> category,
    @Nullable @Size(max = 50) List<@Size(max = 100) String> country,
    @Nullable @Size(max = 50) List<@Size(max = 200) @Pattern(regexp = "[a-z0-9-]+:.+") String> spec,
    @Nullable @Min(0) @Max(1_000_000_000) Long minPricePaise,
    @Nullable @Min(0) @Max(1_000_000_000) Long maxPricePaise,
    @Nullable ListOrder sort,
    @Nullable @Min(1) @Max(10_000) Integer page,
    @Nullable @Min(1) @Max(100) Integer size) {

  ListRequest {
    brand = tidy(brand);
    category = tidy(category);
    country = tidy(country);
    spec = tidy(spec);
    page = page == null ? 1 : page;
    size = size == null ? 24 : size;
  }

  /** A form sends a field that nobody filled in as "brand=", and that is no choice. */
  private static List<String> tidy(@Nullable List<String> typed) {
    return typed == null
        ? List.of()
        : typed.stream().map(Tidy::text).filter(Objects::nonNull).distinct().toList();
  }

  Filters filters() {
    var chosen = new HashMap<String, List<String>>();
    chosen.put(Filters.BRAND, brand);
    chosen.put(Filters.CATEGORY, category);
    chosen.put(Filters.COUNTRY, country);
    for (String item : spec) {
      int colon = item.indexOf(':');
      chosen
          .computeIfAbsent(Filters.SPEC + item.substring(0, colon), key -> new ArrayList<>())
          .add(item.substring(colon + 1));
    }
    chosen.values().removeIf(List::isEmpty);
    return new Filters(chosen, money(minPricePaise), money(maxPricePaise));
  }

  private static @Nullable Money money(@Nullable Long paise) {
    return paise == null ? null : new Money(paise);
  }
}
