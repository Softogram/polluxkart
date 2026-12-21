package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.internal.AreaContent;
import com.polluxkart.inventory.internal.AreaParts;
import com.polluxkart.inventory.internal.AreaParts.Circle;
import com.polluxkart.inventory.internal.AreaParts.District;
import com.polluxkart.inventory.internal.DeliveryArea;
import com.polluxkart.inventory.internal.DeliveryRule;
import com.polluxkart.inventory.internal.Point;
import com.polluxkart.shared.IndianState;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The delivery areas, their parts, and the one row of their list, as the database keeps them. */
@Repository
public class DeliveryAreaRows {

  /** How many parts go to the database at once. */
  private static final int BATCH = 1000;

  private static final String COLUMNS =
      "a.id, a.name, a.everywhere_else, a.rule, a.fewest_days, a.most_days, a.cash_on_delivery, a.version";

  private final JdbcClient database;
  private final JdbcTemplate batches;

  public DeliveryAreaRows(JdbcClient database, JdbcTemplate batches) {
    this.database = database;
    this.batches = batches;
  }

  /**
   * The version of the order, and which area is "Everywhere else".
   *
   * @param everywhereElse the id of the last area
   */
  public record ListRow(long version, UUID everywhereElse) {}

  /**
   * One area in the list, with counts instead of its parts.
   *
   * @param states how many states it names, and so on for the other kinds
   */
  public record Row(
      DeliveryArea area, int states, int districts, int pincodes, int circles) {}

  /**
   * A part with its id, which the counts of the coverage name.
   *
   * @param part an {@link IndianState}, a {@link District}, the digits of a pincode, or a {@link Circle}
   */
  public record StoredPart(UUID id, Object part) {}

  public ListRow list() {
    return database
        .sql("SELECT version, everywhere_else FROM inventory.delivery_area_list")
        .query((row, number) -> new ListRow(row.getLong("version"), row.getObject("everywhere_else", UUID.class)))
        .single();
  }

  /**
   * And holds it until the transaction ends. Whoever adds, deletes or moves an area holds it first, so that
   * such changes wait for each other, and a place in the list is never given twice.
   */
  public ListRow holdList() {
    return database
        .sql("SELECT version, everywhere_else FROM inventory.delivery_area_list FOR UPDATE")
        .query((row, number) -> new ListRow(row.getLong("version"), row.getObject("everywhere_else", UUID.class)))
        .single();
  }

  public void listChanged() {
    database.sql("UPDATE inventory.delivery_area_list SET version = version + 1").update();
  }

  /** Every area in the order of the list, "Everywhere else" last, each with how many parts of each kind. */
  public List<Row> all() {
    return database
        .sql(
            "SELECT "
                + COLUMNS
                + """
                , count(*) FILTER (WHERE p.kind = 'STATE')::int AS states,
                  count(*) FILTER (WHERE p.kind = 'DISTRICT')::int AS districts,
                  count(*) FILTER (WHERE p.kind = 'PINCODE')::int AS pincodes,
                  count(*) FILTER (WHERE p.kind = 'CIRCLE')::int AS circles
                 FROM inventory.delivery_areas a
                 LEFT JOIN inventory.delivery_area_parts p ON p.area_id = a.id
                GROUP BY a.id
                ORDER BY a.position NULLS LAST
                """)
        .query(
            (row, number) ->
                new Row(
                    area(row, AreaParts.NONE),
                    row.getInt("states"),
                    row.getInt("districts"),
                    row.getInt("pincodes"),
                    row.getInt("circles")))
        .list();
  }

  /** The ids of the areas in the order of the list, without "Everywhere else". */
  public List<UUID> order() {
    return database
        .sql("SELECT id FROM inventory.delivery_areas WHERE NOT everywhere_else ORDER BY position")
        .query(UUID.class)
        .list();
  }

  public Optional<DeliveryArea> read(UUID id) {
    return area(id, "");
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public Optional<DeliveryArea> hold(UUID id) {
    return area(id, " FOR UPDATE");
  }

  /** The area first, so that its parts are read after the lock, as the last change left them. */
  private Optional<DeliveryArea> area(UUID id, String lock) {
    return database
        .sql("SELECT " + COLUMNS + " FROM inventory.delivery_areas a WHERE a.id = :id" + lock)
        .param("id", id)
        .query((row, number) -> area(row, AreaParts.NONE))
        .optional()
        .map(
            area -> {
              AreaContent content = area.content();
              return new DeliveryArea(
                  area.id(),
                  area.everywhereElse(),
                  area.version(),
                  new AreaContent(
                      content.name(),
                      gathered(parts(id)),
                      content.rule(),
                      content.fewestDays(),
                      content.mostDays(),
                      content.cashOnDelivery()));
            });
  }

  /** In the order of their kinds, and then of their values. */
  public List<StoredPart> parts(UUID area) {
    return database
        .sql(
            """
            SELECT id, kind, state, district, pincode, latitude, longitude, radius_metres
              FROM inventory.delivery_area_parts
             WHERE area_id = :area
             ORDER BY kind, state, district, pincode, latitude, longitude, radius_metres
            """)
        .param("area", area)
        .query((row, number) -> new StoredPart(row.getObject("id", UUID.class), part(row)))
        .list();
  }

  /**
   * Adds an area at a place in the list, without its parts. Empty when another area has this name already.
   */
  public Optional<UUID> add(AreaContent content, int position) {
    return database
        .sql(
            """
            INSERT INTO inventory.delivery_areas
                   (name, position, rule, fewest_days, most_days, cash_on_delivery)
            VALUES (:name, :position, :rule, :fewest, :most, :cash)
            -- Only a name that another area has, in any letters. The places are held by the lock of the list.
            ON CONFLICT ((lower(name))) DO NOTHING
            RETURNING id
            """)
        .param("name", content.name())
        .param("position", position)
        .param("rule", content.rule().name())
        .param("fewest", content.fewestDays())
        .param("most", content.mostDays())
        .param("cash", content.cashOnDelivery())
        .query(UUID.class)
        .optional();
  }

  /**
   * Its name and what shoppers read there, with a new version. Returns false when another area has this name.
   * PostgreSQL accepts nothing more in this transaction then.
   */
  public boolean change(UUID id, AreaContent content) {
    try {
      database
          .sql(
              """
              UPDATE inventory.delivery_areas
                 SET name = :name, rule = :rule, fewest_days = :fewest, most_days = :most,
                     cash_on_delivery = :cash, version = version + 1
               WHERE id = :id
              """)
          .param("id", id)
          .param("name", content.name())
          .param("rule", content.rule().name())
          .param("fewest", content.fewestDays())
          .param("most", content.mostDays())
          .param("cash", content.cashOnDelivery())
          .update();
      return true;
    } catch (DuplicateKeyException taken) {
      return false;
    }
  }

  /** Its parts go with it. */
  public void delete(UUID id) {
    database.sql("DELETE FROM inventory.delivery_areas WHERE id = :id").param("id", id).update();
  }

  /** A place above every area. Places may fall below 1: only their order counts. */
  public int placeFirst() {
    return database
        .sql("SELECT coalesce(min(position), 1) - 1 FROM inventory.delivery_areas")
        .query(Integer.class)
        .single();
  }

  /** A place below every area but "Everywhere else", which has none. */
  public int placeLast() {
    return database
        .sql("SELECT coalesce(max(position), 0) + 1 FROM inventory.delivery_areas")
        .query(Integer.class)
        .single();
  }

  /** Writes places 1, 2, 3 and on in this order. The database checks at the end that no two are equal. */
  public void place(List<UUID> order) {
    List<Object[]> rows = new ArrayList<>();
    for (int at = 0; at < order.size(); at++) {
      rows.add(new Object[] {at + 1, order.get(at)});
    }
    batches.batchUpdate("UPDATE inventory.delivery_areas SET position = ? WHERE id = ?", rows);
  }

  public void replaceParts(UUID area, AreaParts parts) {
    database.sql("DELETE FROM inventory.delivery_area_parts WHERE area_id = :area").param("area", area).update();
    List<Object[]> rows = new ArrayList<>();
    parts.states().forEach(state -> rows.add(row(area, "STATE", state.name(), null, null, null, null, null)));
    parts
        .districts()
        .forEach(
            district ->
                rows.add(row(area, "DISTRICT", district.state().name(), district.name(), null, null, null, null)));
    parts.pincodes().forEach(pincode -> rows.add(row(area, "PINCODE", null, null, pincode, null, null, null)));
    parts
        .circles()
        .forEach(
            circle ->
                rows.add(
                    row(
                        area,
                        "CIRCLE",
                        null,
                        null,
                        null,
                        circle.middle().latitude(),
                        circle.middle().longitude(),
                        circle.radiusMetres())));
    batches.batchUpdate(
        """
        INSERT INTO inventory.delivery_area_parts
               (area_id, kind, state, district, pincode, latitude, longitude, radius_metres)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        rows,
        BATCH,
        (statement, values) -> {
          for (int at = 0; at < values.length; at++) {
            statement.setObject(at + 1, values[at]);
          }
        });
  }

  private static Object[] row(
      UUID area,
      String kind,
      @Nullable String state,
      @Nullable String district,
      @Nullable String pincode,
      @Nullable BigDecimal latitude,
      @Nullable BigDecimal longitude,
      @Nullable Integer radius) {
    return new Object[] {area, kind, state, district, pincode, latitude, longitude, radius};
  }

  private static DeliveryArea area(ResultSet row, AreaParts parts) throws SQLException {
    return new DeliveryArea(
        row.getObject("id", UUID.class),
        row.getBoolean("everywhere_else"),
        row.getLong("version"),
        new AreaContent(
            row.getString("name"),
            parts,
            DeliveryRule.valueOf(row.getString("rule")),
            row.getObject("fewest_days", Integer.class),
            row.getObject("most_days", Integer.class),
            row.getBoolean("cash_on_delivery")));
  }

  private static Object part(ResultSet row) throws SQLException {
    return switch (row.getString("kind")) {
      case "STATE" -> IndianState.valueOf(row.getString("state"));
      case "DISTRICT" -> new District(IndianState.valueOf(row.getString("state")), row.getString("district"));
      case "PINCODE" -> row.getString("pincode");
      default ->
          new Circle(
              new Point(row.getBigDecimal("latitude"), row.getBigDecimal("longitude")),
              row.getInt("radius_metres"));
    };
  }

  /** Puts parts of every kind back into one {@link AreaParts}. */
  public static AreaParts gathered(List<StoredPart> stored) {
    List<IndianState> states = new ArrayList<>();
    List<District> districts = new ArrayList<>();
    List<String> pincodes = new ArrayList<>();
    List<Circle> circles = new ArrayList<>();
    for (StoredPart each : stored) {
      switch (each.part()) {
        case IndianState state -> states.add(state);
        case District district -> districts.add(district);
        case String pincode -> pincodes.add(pincode);
        case Circle circle -> circles.add(circle);
        default -> throw new IllegalStateException("a part of no kind: " + each.part());
      }
    }
    return new AreaParts(states, districts, pincodes, circles);
  }
}
