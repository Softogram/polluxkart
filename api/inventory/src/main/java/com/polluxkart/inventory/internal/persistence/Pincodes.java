package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.PincodePlace;
import com.polluxkart.shared.IndianState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The pincodes of the India Post directory that were imported, each with its district and state. */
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

  /** With one query, from the pincode and the rule of its zone. */
  public DeliveryEstimate estimateFor(Pincode pincode) {
    return database
        .sql(
            """
            SELECT p.district, p.state, z.rule, z.fewest_days, z.most_days
              FROM inventory.pincodes p
              JOIN inventory.delivery_zones z ON z.state = p.state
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
                        row.getObject("most_days", Integer.class));
                case "NOT_DELIVERED" ->
                    new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, district, state, null, null);
                default ->
                    new DeliveryEstimate(DeliveryOutcome.NOT_DECIDED, district, state, null, null);
              };
            })
        .optional()
        .orElseGet(DeliveryEstimate::unknown);
  }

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

  /** Every pincode that the shop knows. About 20,000 for the whole of India. */
  public Map<String, PincodePlace> all() {
    Map<String, PincodePlace> all = new HashMap<>();
    database
        .sql("SELECT pincode, district, state FROM inventory.pincodes")
        .query(
            (row, number) ->
                new Entry(
                    row.getString("pincode"),
                    new PincodePlace(row.getString("district"), IndianState.valueOf(row.getString("state")))))
        .list()
        .forEach(entry -> all.put(entry.pincode(), entry.place()));
    return all;
  }

  public void add(Map<String, PincodePlace> places) {
    batches.batchUpdate(
        "INSERT INTO inventory.pincodes (pincode, district, state) VALUES (?, ?, ?)",
        entries(places),
        BATCH,
        (statement, entry) -> {
          statement.setString(1, entry.pincode());
          statement.setString(2, entry.place().district());
          statement.setString(3, entry.place().state().name());
        });
  }

  public void change(Map<String, PincodePlace> places) {
    batches.batchUpdate(
        "UPDATE inventory.pincodes SET district = ?, state = ? WHERE pincode = ?",
        entries(places),
        BATCH,
        (statement, entry) -> {
          statement.setString(1, entry.place().district());
          statement.setString(2, entry.place().state().name());
          statement.setString(3, entry.pincode());
        });
  }

  private static List<Entry> entries(Map<String, PincodePlace> places) {
    return places.entrySet().stream().map(each -> new Entry(each.getKey(), each.getValue())).toList();
  }
}
