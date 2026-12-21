package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.PincodeAt;
import com.polluxkart.inventory.internal.Point;
import com.polluxkart.inventory.internal.SomePincodes;
import com.polluxkart.shared.IndianState;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Which delivery area answers for a pincode, worked out from the areas each time. The views
 * {@code inventory.delivery_coverage} and {@code inventory.delivery_answers} of the migration say what
 * "covers" and "answers" mean, so that every question here means the same.
 */
@Repository
public class DeliveryAnswers {

  private final JdbcClient database;

  public DeliveryAnswers(JdbcClient database) {
    this.database = database;
  }

  /**
   * One part of an area that covers a pincode.
   *
   * @param kind STATE, DISTRICT, PINCODE or CIRCLE
   * @param metres from the middle of the circle, only for a circle
   * @param radiusMetres of the circle, only for a circle
   */
  public record Cover(UUID area, String kind, @Nullable Integer metres, @Nullable Integer radiusMetres) {}

  /**
   * How many pincodes an area answers for, and how many more it covers that an area higher in the list
   * answers for.
   */
  public record Counts(int answersFor, int coveredAbove) {}

  /**
   * With one query: the pincode, the first area in the list that covers it, or else "Everywhere else". The
   * same order as {@code inventory.delivery_answers}, asked for one pincode, so that indexes find its parts.
   */
  public DeliveryEstimate estimateFor(Pincode pincode) {
    return database
        .sql(
            """
            SELECT p.district, p.state, a.rule, a.fewest_days, a.most_days, a.cash_on_delivery
              FROM inventory.pincodes p
             CROSS JOIN inventory.delivery_area_list list
              JOIN inventory.delivery_areas a ON a.id = coalesce(
                   (SELECT c.area_id
                      FROM inventory.delivery_coverage c
                      JOIN inventory.delivery_areas covering ON covering.id = c.area_id
                     WHERE c.pincode = :pincode
                     ORDER BY covering.position
                     LIMIT 1),
                   list.everywhere_else)
             WHERE p.pincode = :pincode
            """)
        .param("pincode", pincode.digits())
        .query(
            (row, number) -> {
              String district = row.getString("district");
              IndianState state = IndianState.valueOf(row.getString("state"));
              return switch (row.getString("rule")) {
                case "IN_DAYS" ->
                    new DeliveryEstimate(
                        DeliveryOutcome.IN_DAYS,
                        district,
                        state,
                        row.getObject("fewest_days", Integer.class),
                        row.getObject("most_days", Integer.class),
                        row.getBoolean("cash_on_delivery"));
                case "NOT_DELIVERED" ->
                    new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, district, state, null, null, false);
                default -> new DeliveryEstimate(DeliveryOutcome.NOT_DECIDED, district, state, null, null, false);
              };
            })
        .optional()
        .orElseGet(DeliveryEstimate::unknown);
  }

  /** For every pincode of the directory, the id of the area that answers for it. About 20,000 for India. */
  public Map<String, UUID> all() {
    Map<String, UUID> all = new HashMap<>();
    database
        .sql("SELECT pincode, area_id FROM inventory.delivery_answers")
        .query(
            (row, number) -> Map.entry(row.getString("pincode"), row.getObject("area_id", UUID.class)))
        .list()
        .forEach(entry -> all.put(entry.getKey(), entry.getValue()));
    return all;
  }

  /** For every area, with two queries over every pincode. */
  public Map<UUID, Counts> counts() {
    Map<UUID, Integer> answers = new HashMap<>();
    database
        .sql("SELECT area_id, count(*)::int AS pincodes FROM inventory.delivery_answers GROUP BY area_id")
        .query((row, number) -> Map.entry(row.getObject("area_id", UUID.class), row.getInt("pincodes")))
        .list()
        .forEach(entry -> answers.put(entry.getKey(), entry.getValue()));
    Map<UUID, Counts> counts = new HashMap<>();
    database
        .sql(
            """
            SELECT area_id, count(DISTINCT pincode)::int AS pincodes
              FROM inventory.delivery_coverage
             GROUP BY area_id
            """)
        .query((row, number) -> Map.entry(row.getObject("area_id", UUID.class), row.getInt("pincodes")))
        .list()
        .forEach(
            entry -> {
              int answered = answers.getOrDefault(entry.getKey(), 0);
              counts.put(entry.getKey(), new Counts(answered, entry.getValue() - answered));
            });
    answers.forEach((area, answered) -> counts.putIfAbsent(area, new Counts(answered, 0)));
    return counts;
  }

  /** The pincodes that an area answers for. */
  public SomePincodes answeredBy(UUID area, int first) {
    return some(
        """
        FROM inventory.delivery_answers d
        JOIN inventory.pincodes p ON p.pincode = d.pincode
       WHERE d.area_id = :area
        """,
        area,
        first);
  }

  /**
   * Pincodes without a point in the districts that the circles of an area reach, which no circle can cover.
   * So an admin can add them as pincodes.
   */
  public SomePincodes withoutPointNearCircles(UUID area, int first) {
    return some(
        """
        FROM inventory.pincodes p
       WHERE p.latitude IS NULL
         AND (p.state, p.district) IN (
             SELECT near.state, near.district
               FROM inventory.delivery_coverage c
               JOIN inventory.pincodes near ON near.pincode = c.pincode
              WHERE c.area_id = :area AND c.kind = 'CIRCLE')
        """,
        area,
        first);
  }

  private SomePincodes some(String from, UUID area, int first) {
    List<PincodeAt> places =
        database
            .sql("SELECT p.pincode, p.district, p.state, p.latitude, p.longitude " + from + " ORDER BY p.pincode LIMIT :first")
            .param("area", area)
            .param("first", first)
            .query((row, number) -> place(row))
            .list();
    int count =
        database.sql("SELECT count(*)::int " + from).param("area", area).query(Integer.class).single();
    return new SomePincodes(places, count);
  }

  /** For each part of an area, how many pincodes it covers. A part that covers none is missing. */
  public Map<UUID, Integer> coveredByEachPart(UUID area) {
    Map<UUID, Integer> covered = new HashMap<>();
    database
        .sql(
            """
            SELECT part_id, count(*)::int AS pincodes
              FROM inventory.delivery_coverage
             WHERE area_id = :area
             GROUP BY part_id
            """)
        .param("area", area)
        .query((row, number) -> Map.entry(row.getObject("part_id", UUID.class), row.getInt("pincodes")))
        .list()
        .forEach(entry -> covered.put(entry.getKey(), entry.getValue()));
    return covered;
  }

  public Optional<PincodeAt> place(Pincode pincode) {
    return database
        .sql("SELECT pincode, district, state, latitude, longitude FROM inventory.pincodes WHERE pincode = :pincode")
        .param("pincode", pincode.digits())
        .query((row, number) -> place(row))
        .optional();
  }

  /**
   * Every part of every area that covers the pincode, in the order of the list, and within an area the most
   * exact first: its pincode, its district, its state, and then the nearest circle.
   */
  public List<Cover> coversOf(Pincode pincode) {
    return database
        .sql(
            """
            SELECT c.area_id, c.kind, c.metres, part.radius_metres
              FROM inventory.delivery_coverage c
              JOIN inventory.delivery_areas a ON a.id = c.area_id
              JOIN inventory.delivery_area_parts part ON part.id = c.part_id
             WHERE c.pincode = :pincode
             ORDER BY a.position,
                      array_position(ARRAY['PINCODE', 'DISTRICT', 'STATE', 'CIRCLE'], c.kind),
                      c.metres
            """)
        .param("pincode", pincode.digits())
        .query(
            (row, number) ->
                new Cover(
                    row.getObject("area_id", UUID.class),
                    row.getString("kind"),
                    row.getObject("metres", Integer.class),
                    row.getObject("radius_metres", Integer.class)))
        .list();
  }

  /** The pincodes of a list that the directory does not have, in their order. */
  public List<String> notInDirectory(Collection<String> pincodes) {
    return database
        .sql(
            """
            SELECT asked FROM unnest(CAST(:pincodes AS text[])) AS asked
             WHERE NOT EXISTS (SELECT 1 FROM inventory.pincodes p WHERE p.pincode = asked)
             ORDER BY asked
            """)
        .param("pincodes", pincodes.toArray(String[]::new))
        .query(String.class)
        .list();
  }

  private static PincodeAt place(ResultSet row) throws SQLException {
    BigDecimal latitude = row.getBigDecimal("latitude");
    return new PincodeAt(
        row.getString("pincode"),
        row.getString("district"),
        IndianState.valueOf(row.getString("state")),
        latitude == null ? null : new Point(latitude, row.getBigDecimal("longitude")));
  }
}
