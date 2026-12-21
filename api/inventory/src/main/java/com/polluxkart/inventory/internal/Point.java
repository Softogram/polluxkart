package com.polluxkart.inventory.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A place on Earth inside India, as a latitude and a longitude with six decimals, which is about ten
 * centimetres. Both have six decimals always, so that two equal points are equal records.
 */
public record Point(BigDecimal latitude, BigDecimal longitude) {

  /** India lies between these, north and east. */
  public static final BigDecimal SOUTH = BigDecimal.valueOf(6);

  public static final BigDecimal NORTH = BigDecimal.valueOf(38);
  public static final BigDecimal WEST = BigDecimal.valueOf(68);
  public static final BigDecimal EAST = BigDecimal.valueOf(98);

  /** Six decimals, as the database keeps them. */
  public static final int DECIMALS = 6;

  public Point {
    latitude = latitude.setScale(DECIMALS, RoundingMode.HALF_UP);
    longitude = longitude.setScale(DECIMALS, RoundingMode.HALF_UP);
    if (!isInIndia(latitude, longitude)) {
      throw new IllegalArgumentException("a point outside India: " + latitude + ", " + longitude);
    }
  }

  static boolean isInIndia(BigDecimal latitude, BigDecimal longitude) {
    return latitude.compareTo(SOUTH) >= 0
        && latitude.compareTo(NORTH) <= 0
        && longitude.compareTo(WEST) >= 0
        && longitude.compareTo(EAST) <= 0;
  }

  /**
   * The median of the latitudes and the median of the longitudes, each on its own, so that one post office
   * far away does not move the point of its pincode. With an even number, the two in the middle are
   * averaged. The order of the points changes nothing.
   */
  static Optional<Point> medianOf(List<Point> points) {
    if (points.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new Point(
            median(points.stream().map(Point::latitude).toList()),
            median(points.stream().map(Point::longitude).toList())));
  }

  private static BigDecimal median(List<BigDecimal> values) {
    List<BigDecimal> sorted = values.stream().sorted(Comparator.naturalOrder()).toList();
    int middle = sorted.size() / 2;
    if (sorted.size() % 2 == 1) {
      return sorted.get(middle);
    }
    return sorted
        .get(middle - 1)
        .add(sorted.get(middle))
        .divide(BigDecimal.TWO, DECIMALS, RoundingMode.HALF_UP);
  }

  @Override
  public String toString() {
    return latitude.toPlainString() + ", " + longitude.toPlainString();
  }
}
