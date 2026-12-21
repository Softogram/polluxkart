package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.shared.IndianState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What a delivery area covers: whole states, districts, pincodes and circles, in any mix. Each list is
 * sorted and holds each thing once, so that two equal sets of parts are equal records, and a save that
 * changes nothing can be noticed.
 */
public record AreaParts(
    List<IndianState> states, List<District> districts, List<String> pincodes, List<Circle> circles) {

  /** What "Everywhere else" covers: nothing of its own. */
  public static final AreaParts NONE = new AreaParts(List.of(), List.of(), List.of(), List.of());

  /** India has about 20,000 pincodes. */
  public static final int MOST_PINCODES = 20_000;

  /** India has fewer than 800 districts. */
  public static final int MOST_DISTRICTS = 1_000;

  public static final int MOST_CIRCLES = 20;

  /** How many pincodes of a list the audit log names. It counts the others. */
  static final int NAMED_PINCODES = 20;

  public AreaParts {
    states = states.stream().distinct().sorted().toList();
    districts =
        districts.stream()
            .distinct()
            .sorted(Comparator.comparing(District::state).thenComparing(District::name))
            .toList();
    pincodes = pincodes.stream().map(digits -> new Pincode(digits).digits()).distinct().sorted().toList();
    circles =
        circles.stream()
            .distinct()
            .sorted(
                Comparator.comparing((Circle circle) -> circle.middle().latitude())
                    .thenComparing(circle -> circle.middle().longitude())
                    .thenComparingInt(Circle::radiusMetres))
            .toList();
  }

  public boolean isEmpty() {
    return states.isEmpty() && districts.isEmpty() && pincodes.isEmpty() && circles.isEmpty();
  }

  /**
   * For the audit log, such as "states GOA; districts UTTAR_PRADESH Lucknow; 3 pincodes: 226001, 226002,
   * 226003; circle 28.610000, 77.210000, 15000 m". A long list of pincodes is counted, and only its first are
   * named.
   */
  String described() {
    List<String> parts = new ArrayList<>();
    if (!states.isEmpty()) {
      parts.add("states " + states.stream().map(Enum::name).collect(Collectors.joining(", ")));
    }
    if (!districts.isEmpty()) {
      parts.add(
          "districts "
              + districts.stream()
                  .map(district -> district.state().name() + " " + district.name())
                  .collect(Collectors.joining(", ")));
    }
    if (!pincodes.isEmpty()) {
      String named = String.join(", ", pincodes.subList(0, Math.min(NAMED_PINCODES, pincodes.size())));
      parts.add(
          (pincodes.size() == 1 ? "1 pincode: " : pincodes.size() + " pincodes: ")
              + named
              + (pincodes.size() > NAMED_PINCODES ? ", ..." : ""));
    }
    for (Circle circle : circles) {
      parts.add("circle " + circle.middle() + ", " + circle.radiusMetres() + " m");
    }
    return String.join("; ", parts);
  }

  /**
   * A district of a state, written as the import writes it, such as "Lucknow" for "LUCKNOW", so that it
   * meets the pincodes of the directory.
   */
  public record District(IndianState state, String name) {

    public District {
      name = DirectoryFile.tidy(name);
      if (name.isEmpty() || name.length() > DirectoryFile.LONGEST_DISTRICT) {
        throw new IllegalArgumentException("a district has 1 to 80 letters");
      }
    }
  }

  /**
   * Every pincode whose point is no farther from the middle than the radius, measured along the Earth to the
   * nearest metre.
   */
  public record Circle(Point middle, int radiusMetres) {

    public static final int SMALLEST = 1_000;
    public static final int LARGEST = 500_000;

    public Circle {
      if (radiusMetres < SMALLEST || radiusMetres > LARGEST) {
        throw new IllegalArgumentException("a radius is 1 to 500 km");
      }
    }
  }
}
