package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the name of a state as the India Post directory writes it, such as "UTTAR PRADESH", "Jammu & Kashmir"
 * or "THE DADRA AND NAGAR HAVELI AND DAMAN AND DIU", and some older names.
 */
final class StateNames {

  private static final Map<String, IndianState> NAMES = new HashMap<>();

  static {
    for (IndianState state : IndianState.values()) {
      NAMES.put(state.name().replace('_', ' '), state);
    }
    // Older names, and ways of writing that circulate in older copies of the directory.
    NAMES.put("ORISSA", IndianState.ODISHA);
    NAMES.put("PONDICHERRY", IndianState.PUDUCHERRY);
    NAMES.put("UTTARANCHAL", IndianState.UTTARAKHAND);
    NAMES.put("CHATTISGARH", IndianState.CHHATTISGARH);
    NAMES.put("CHHATISGARH", IndianState.CHHATTISGARH);
    NAMES.put("NCT OF DELHI", IndianState.DELHI);
    NAMES.put("ANDAMAN AND NICOBAR", IndianState.ANDAMAN_AND_NICOBAR_ISLANDS);
    // These two became one union territory in 2020.
    NAMES.put("DADRA AND NAGAR HAVELI", IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU);
    NAMES.put("DAMAN AND DIU", IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU);
  }

  private StateNames() {}

  static Optional<IndianState> of(String written) {
    String name =
        written
            .toUpperCase(Locale.ROOT)
            .replace("&", " AND ")
            .replaceAll("[^A-Z]+", " ")
            .trim();
    if (name.startsWith("THE ")) {
      name = name.substring("THE ".length());
    }
    return Optional.ofNullable(NAMES.get(name));
  }
}
