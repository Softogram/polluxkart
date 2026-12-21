package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.internal.DeliveryZone;
import com.polluxkart.inventory.internal.ZoneRule;
import com.polluxkart.shared.IndianState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The 36 zones of the shop, one for each state and union territory. */
@Repository
public class DeliveryZones {

  private static final String COLUMNS =
      "z.state, z.rule, z.fewest_days, z.most_days, z.version, coalesce(c.pincodes, 0) AS pincodes";

  private final JdbcClient database;

  DeliveryZones(JdbcClient database) {
    this.database = database;
  }

  /** Each with the number of its pincodes, with one query, in the order of the names in the database. */
  public List<DeliveryZone> all() {
    return database
        .sql(
            "SELECT "
                + COLUMNS
                + """
                 FROM inventory.delivery_zones z
                 LEFT JOIN (SELECT state, count(*)::int AS pincodes FROM inventory.pincodes GROUP BY state) c
                        ON c.state = z.state
                ORDER BY z.state
                """)
        .query(DeliveryZones::zone)
        .list();
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public DeliveryZone hold(IndianState state) {
    return database
        .sql(
            "SELECT "
                + COLUMNS
                + """
                 FROM inventory.delivery_zones z
                 LEFT JOIN (SELECT state, count(*)::int AS pincodes FROM inventory.pincodes
                             WHERE state = :state GROUP BY state) c
                        ON c.state = z.state
                WHERE z.state = :state
                  FOR UPDATE OF z
                """)
        .param("state", state.name())
        .query(DeliveryZones::zone)
        .single();
  }

  public void change(
      IndianState state, ZoneRule rule, @Nullable Integer fewestDays, @Nullable Integer mostDays) {
    database
        .sql(
            """
            UPDATE inventory.delivery_zones
               SET rule = :rule, fewest_days = :fewest, most_days = :most, version = version + 1
             WHERE state = :state
            """)
        .param("state", state.name())
        .param("rule", rule.name())
        .param("fewest", fewestDays)
        .param("most", mostDays)
        .update();
  }

  private static DeliveryZone zone(ResultSet row, int number) throws SQLException {
    return new DeliveryZone(
        IndianState.valueOf(row.getString("state")),
        ZoneRule.valueOf(row.getString("rule")),
        row.getObject("fewest_days", Integer.class),
        row.getObject("most_days", Integer.class),
        row.getLong("version"),
        row.getInt("pincodes"));
  }
}
