package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.internal.DistrictCount;
import com.polluxkart.inventory.internal.PincodePlace;
import com.polluxkart.inventory.internal.Point;
import com.polluxkart.shared.IndianState;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The pincodes of the India Post directory that were imported, each with its district, its state and its
 * point.
 */
@Repository
public class Pincodes {

  /** How many rows go to the database at once. */
  private static final int BATCH = 1000;

  private final JdbcClient database;
  private final JdbcTemplate batches;

  Pincodes(JdbcClient database, JdbcTemplate batches) {
    this.database = database;
    this.batches = batches;
  }

  private record Entry(String pincode, PincodePlace place) {}

  /**
   * Until the transaction ends, nobody else may change a pincode, and a second import waits. Reading goes on,
   * so shoppers notice nothing.
   */
  public void holdForImport() {
    database.sql("LOCK TABLE inventory.pincodes IN EXCLUSIVE MODE").update();
  }

  public int count() {
    return database.sql("SELECT count(*) FROM inventory.pincodes").query(Integer.class).single();
  }

  /** Every district of every state, in the order of the states' codes and then of the names. */
  public List<DistrictCount> districts() {
    return database
        .sql(
            """
            SELECT state, district, count(*)::int AS pincodes
              FROM inventory.pincodes
             GROUP BY state, district
             ORDER BY state, district
            """)
        .query(
            (row, number) ->
                new DistrictCount(
                    IndianState.valueOf(row.getString("state")),
                    row.getString("district"),
                    row.getInt("pincodes")))
        .list();
  }

  /** Every pincode that the shop knows. About 20,000 for the whole of India. */
  public Map<String, PincodePlace> all() {
    Map<String, PincodePlace> all = new HashMap<>();
    database
        .sql("SELECT pincode, district, state, latitude, longitude FROM inventory.pincodes")
        .query(
            (row, number) -> {
              BigDecimal latitude = row.getBigDecimal("latitude");
              return new Entry(
                  row.getString("pincode"),
                  new PincodePlace(
                      row.getString("district"),
                      IndianState.valueOf(row.getString("state")),
                      latitude == null ? null : new Point(latitude, row.getBigDecimal("longitude"))));
            })
        .list()
        .forEach(entry -> all.put(entry.pincode(), entry.place()));
    return all;
  }

  public void add(Map<String, PincodePlace> places) {
    batches.batchUpdate(
        """
        INSERT INTO inventory.pincodes (pincode, district, state, latitude, longitude)
        VALUES (?, ?, ?, ?, ?)
        """,
        entries(places),
        BATCH,
        (statement, entry) -> {
          statement.setString(1, entry.pincode());
          statement.setString(2, entry.place().district());
          statement.setString(3, entry.place().state().name());
          Point point = entry.place().point();
          statement.setBigDecimal(4, point == null ? null : point.latitude());
          statement.setBigDecimal(5, point == null ? null : point.longitude());
        });
  }

  /** Each place as it is given, its point too. */
  public void change(Map<String, PincodePlace> places) {
    batches.batchUpdate(
        "UPDATE inventory.pincodes SET district = ?, state = ?, latitude = ?, longitude = ? WHERE pincode = ?",
        entries(places),
        BATCH,
        (statement, entry) -> {
          statement.setString(1, entry.place().district());
          statement.setString(2, entry.place().state().name());
          Point point = entry.place().point();
          statement.setBigDecimal(3, point == null ? null : point.latitude());
          statement.setBigDecimal(4, point == null ? null : point.longitude());
          statement.setString(5, entry.pincode());
        });
  }

  /** How many pincodes have no point, so that no circle covers them. */
  public int withoutPoint() {
    return database
        .sql("SELECT count(*)::int FROM inventory.pincodes WHERE latitude IS NULL")
        .query(Integer.class)
        .single();
  }

  private static List<Entry> entries(Map<String, PincodePlace> places) {
    return places.entrySet().stream().map(each -> new Entry(each.getKey(), each.getValue())).toList();
  }
}
