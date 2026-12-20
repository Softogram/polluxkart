package com.polluxkart.catalog.internal;

import com.polluxkart.shared.Money;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What a shopper chose for a list. Two choices of one filter mean "one or the other", and all filters must
 * be true together.
 *
 * @param chosen by the name of the filter, which is one of those below or {@link #SPEC} with the key of a
 *     specification, such as "spec:colour". A filter without a choice is not here
 * @param lowest null means any, as for {@code highest}
 */
public record Filters(
    Map<String, List<String>> chosen, @Nullable Money lowest, @Nullable Money highest) {

  public static final String BRAND = "brand";
  public static final String CATEGORY = "category";
  public static final String COUNTRY = "country";

  /** It keeps a specification that is named "Brand" apart from the brand. */
  public static final String SPEC = "spec:";

  boolean has(Option option) {
    return chosen.getOrDefault(option.filter(), List.of()).contains(option.value());
  }

  /**
   * One choice that a list offers.
   *
   * @param filter as in {@link #chosen}
   * @param name only for a brand or a category, whose value is the last part of its web address
   * @param products how many have this and fit all the other filters
   */
  public record Option(String filter, String value, @Nullable String name, long products) {}
}
