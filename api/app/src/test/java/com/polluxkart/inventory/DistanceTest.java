package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.UserId;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * How far a pincode is from the middle of a circle, over the database, because the distance lives in one
 * SQL function that every answer uses. The Earth is taken as a ball with a radius of 6,371,008.8 metres,
 * the mean radius: that is off by at most half a percent, which is 75 metres on a circle of 15 km.
 */
@IntegrationTest
class DistanceTest {

  /** Pincodes that no other test uses: 650000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(650_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private InventoryApi inventory;
  @Autowired private DeliveryAreas areas;

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /** On a ball, a degree along a meridian is as long as a degree along the equator. */
  @Test
  void oneDegreeIs111195Metres() {
    assertThat(metres("26", "80", "27", "80")).isEqualTo(111_195);
    assertThat(metres("0", "80", "0", "81")).isEqualTo(111_195);
  }

  @Test
  void aQuarterOfTheEarthIs10007557Metres() {
    assertThat(metres("0", "0", "90", "0")).isEqualTo(10_007_557);
    assertThat(metres("0", "0", "0", "90")).isEqualTo(10_007_557);
  }

  @Test
  void aPointIsNoDistanceFromItself() {
    assertThat(metres("26.800000", "80.900000", "26.800000", "80.900000")).isZero();
  }

  @Test
  void bothWaysRoundAreTheSame() {
    assertThat(metres("26.8", "80.9", "28.61", "77.21")).isEqualTo(metres("28.61", "77.21", "26.8", "80.9"));
  }

  /** The formula takes an arcsine, and rounding can push the value under it a hair above 1. */
  @Test
  void theOtherSideOfTheEarthIsANumberAndNoError() {
    assertThat(metres("10", "20", "-10", "-160")).isEqualTo(20_015_114);
  }

  /** The edge is inside, measured to the nearest metre. */
  @ParameterizedTest
  @CsvSource({
    "26.934894, 80.900394, 14999.6, true",
    "26.934901, 80.900470, 15000.4, true",
    "26.934903, 80.900391, 15000.6, false"
  })
  void theEdgeOfACircleOf15Km(String latitude, String longitude, double metres, boolean inside) {
    assertThat(
            database.queryForObject(
                "SELECT inventory.metres_between(26.8, 80.9, ?::numeric, ?::numeric)",
                Double.class,
                latitude,
                longitude))
        .isCloseTo(metres, offset(0.05));
    assertThat(inCircle(latitude, longitude, "26.8", "80.9", 15_000)).isEqualTo(inside);
  }

  /** The same three pincodes, through the answer that a shopper reads. */
  @Test
  void aPincodeOnTheEdgeGetsTheAnswerOfTheCircle() {
    int first = NEXT.getAndAdd(10);
    directory.importDirectory(
        Areas.file(
            first + ",SAMPLE,UTTAR PRADESH,26.934894,80.900394",
            (first + 1) + ",SAMPLE,UTTAR PRADESH,26.934901,80.900470",
            (first + 2) + ",SAMPLE,UTTAR PRADESH,26.934903,80.900391",
            (first + 3) + ",SAMPLE,UTTAR PRADESH,NA,NA"));
    areas.add(ADMIN, Areas.inDays("A circle", Areas.circle("26.8", "80.9", 15_000), 1, 2, true), AreaPlace.FIRST);

    assertThat(outcome(first)).isEqualTo(DeliveryOutcome.IN_DAYS);
    assertThat(outcome(first + 1)).isEqualTo(DeliveryOutcome.IN_DAYS);
    assertThat(outcome(first + 2)).as("60 centimetres too far").isEqualTo(DeliveryOutcome.NOT_DECIDED);
    assertThat(outcome(first + 3)).as("a pincode without a point").isEqualTo(DeliveryOutcome.NOT_DECIDED);
  }

  /**
   * A quick test of a box comes first, so that the database need not measure every pincode. The box is a
   * kilometre larger than the circle, so that it never leaves out a pincode inside it: all round, in the
   * south and the north of India, for the smallest and the largest circle.
   */
  @ParameterizedTest
  @CsvSource({"8.1, 77.5, 1000", "26.8, 80.9, 15000", "37.9, 75.0, 15000", "20.0, 78.0, 500000", "37.0, 75.0, 500000"})
  void theBoxLeavesOutNoPointOfTheCircle(double latitude, double longitude, int radiusMetres) {
    for (int bearing = 0; bearing < 360; bearing += 5) {
      double[] inside = destination(latitude, longitude, bearing, radiusMetres - 1);
      double[] outside = destination(latitude, longitude, bearing, radiusMetres + 2);

      assertThat(inCircle(text(inside[0]), text(inside[1]), text(latitude), text(longitude), radiusMetres))
          .as("%d degrees, a metre inside", bearing)
          .isTrue();
      assertThat(inCircle(text(outside[0]), text(outside[1]), text(latitude), text(longitude), radiusMetres))
          .as("%d degrees, two metres outside", bearing)
          .isFalse();
    }
  }

  private DeliveryOutcome outcome(int pincode) {
    return inventory.deliveryEstimate(new Pincode(String.valueOf(pincode))).outcome();
  }

  private long metres(String fromLatitude, String fromLongitude, String toLatitude, String toLongitude) {
    return database.queryForObject(
        "SELECT round(inventory.metres_between(?::numeric, ?::numeric, ?::numeric, ?::numeric))::bigint",
        Long.class,
        fromLatitude,
        fromLongitude,
        toLatitude,
        toLongitude);
  }

  private boolean inCircle(String latitude, String longitude, String middleLatitude, String middleLongitude, int radius) {
    return database.queryForObject(
        "SELECT inventory.in_circle(?::numeric, ?::numeric, ?::numeric, ?::numeric, ?)",
        Boolean.class,
        latitude,
        longitude,
        middleLatitude,
        middleLongitude,
        radius);
  }

  /** Six decimals, as the shop keeps a point. */
  private static String text(double degrees) {
    return String.format(Locale.ROOT, "%.6f", degrees);
  }

  /** Where one gets from a point, going this far in this direction along a great circle of the same ball. */
  private static double[] destination(double latitude, double longitude, double bearing, double metres) {
    double angle = metres / 6_371_008.8;
    double from = Math.toRadians(latitude);
    double towards = Math.toRadians(bearing);
    double to =
        Math.asin(Math.sin(from) * Math.cos(angle) + Math.cos(from) * Math.sin(angle) * Math.cos(towards));
    double east =
        Math.atan2(
            Math.sin(towards) * Math.sin(angle) * Math.cos(from),
            Math.cos(angle) - Math.sin(from) * Math.sin(to));
    return new double[] {Math.toDegrees(to), longitude + Math.toDegrees(east)};
  }
}
