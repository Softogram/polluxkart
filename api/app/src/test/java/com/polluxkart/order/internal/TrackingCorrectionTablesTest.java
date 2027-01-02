package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The rules that the database keeps for the corrections of tracking numbers (#453), whatever the program does: each
 * statement is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule
 * only. The ids are those of docs/design/test/issue-453-correct-tracking-number.md.
 */
@IntegrationTest
class TrackingCorrectionTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000453"));

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /**
   * T1: a correction of the sale's parcel only while the order is SHIPPED, and of the replacement's only while it is
   * REPLACEMENT_SHIPPED.
   */
  @Test
  void onlyAParcelOnItsWayIsCorrected() {
    Placed shipped = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    Placed delivered = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    Placed back = walk().at(OrderStatus.RTO, true, shopper(), ADMIN);
    Placed replacing = walk().at(OrderStatus.REPLACEMENT_SHIPPED, true, shopper(), ADMIN);
    Placed replaced = walk().at(OrderStatus.REPLACED, true, shopper(), ADMIN);

    for (Placed order : List.of(delivered, back, replacing)) {
      assertThatThrownBy(() -> correction(order, "SALE", 1, saleNumberOf(order), "AWB-RIGHT", UUID.randomUUID()))
          .as(order.number())
          .hasMessageContaining("tracking_corrections_of_parcels_on_their_way");
    }
    for (Placed order : List.of(shipped, replaced)) {
      assertThatThrownBy(() -> correction(order, "REPLACEMENT", 1, "WALKED-X", "AWB-RIGHT", UUID.randomUUID()))
          .as(order.number())
          .hasMessageContaining("tracking_corrections_of_parcels_on_their_way");
    }
    assertThat(rowsOf(shipped, delivered, back, replacing, replaced)).isZero();

    assertThat(correction(shipped, "SALE", 1, saleNumberOf(shipped), "AWB-RIGHT", UUID.randomUUID())).isOne();
    assertThat(correction(replacing, "REPLACEMENT", 1, replacementNumberOf(replacing), "AGAIN-RIGHT", UUID.randomUUID()))
        .isOne();
  }

  /**
   * T2: the first correction starts from the number of the parcel's ship request, and each next one from the number
   * that the one before made.
   */
  @Test
  void eachCorrectionStartsFromTheNumberNow() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    Placed replacing = walk().at(OrderStatus.REPLACEMENT_SHIPPED, true, shopper(), ADMIN);
    String left = saleNumberOf(order);

    assertThatThrownBy(() -> correction(order, "SALE", 1, "AWB-OTHER", "AWB-2", UUID.randomUUID()))
        .hasMessageContaining("tracking_corrections_chain");
    assertThatThrownBy(() -> correction(order, "SALE", 2, left, "AWB-2", UUID.randomUUID()))
        .hasMessageContaining("tracking_corrections_chain");
    assertThatThrownBy(
            () -> correction(replacing, "REPLACEMENT", 1, saleNumberOf(replacing), "AGAIN-2", UUID.randomUUID()))
        .as("the sale's number is not the replacement's")
        .hasMessageContaining("tracking_corrections_chain");
    assertThat(correction(order, "SALE", 1, left, "AWB-2", UUID.randomUUID())).isOne();
    assertThatThrownBy(() -> correction(order, "SALE", 2, left, "AWB-3", UUID.randomUUID()))
        .hasMessageContaining("tracking_corrections_chain");

    assertThat(correction(order, "SALE", 2, "AWB-2", "AWB-3", UUID.randomUUID())).isOne();
    assertThat(rowsOf(order)).isEqualTo(2);
  }

  /** T3: a correction changes the number, and both numbers are 1 to 40 tidy signs. */
  @Test
  void aCorrectionChangesTheNumberToATidyOne() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    String left = saleNumberOf(order);

    for (var refused :
        List.of(
            List.of(left, "tracking_corrections_change"),
            List.of("", "tracking_corrections_to_number_length"),
            List.of("A".repeat(41), "tracking_corrections_to_number_length"),
            List.of(" AWB-2", "tracking_corrections_to_number_tidy"),
            List.of("AWB  2", "tracking_corrections_to_number_tidy"))) {
      assertThatThrownBy(() -> correction(order, "SALE", 1, left, refused.get(0), UUID.randomUUID()))
          .as("'%s'", refused.get(0))
          .hasMessageContaining(refused.get(1));
    }
    // The trigger reads any other word as the replacement's, so only an order whose replacement is on its way reaches
    // the rule of the words.
    Placed replacing = walk().at(OrderStatus.REPLACEMENT_SHIPPED, true, shopper(), ADMIN);
    String again = replacementNumberOf(replacing);
    assertThatThrownBy(() -> correction(replacing, "REPLACEMENT", 1, again, "AGAIN-2", UUID.randomUUID(), "OTHER"))
        .hasMessageContaining("tracking_corrections_parcel_known");
    // A position below 1 has no correction before it, which the trigger finds first.
    assertThatThrownBy(() -> correction(order, "SALE", 0, left, "AWB-2", UUID.randomUUID()))
        .hasMessageContaining("tracking_corrections_chain");
    assertThat(rowsOf(order, replacing)).isZero();
  }

  /** T4: one correction for each position of a parcel, and one for each key. */
  @Test
  void aPositionAndAKeyAreTakenOnce() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    UUID key = UUID.randomUUID();
    assertThat(correction(order, "SALE", 1, saleNumberOf(order), "AWB-2", key)).isOne();

    assertThatThrownBy(() -> correction(order, "SALE", 1, saleNumberOf(order), "AWB-3", UUID.randomUUID()))
        .hasMessageContaining("tracking_corrections_position_once");
    assertThatThrownBy(() -> correction(other, "SALE", 1, saleNumberOf(other), "AWB-2", key))
        .hasMessageContaining("tracking_corrections_key_once");
    assertThat(rowsOf(order, other)).isOne();
  }

  /** T5: the running shop neither changes a correction nor deletes one. */
  @Test
  void aCorrectionStaysAsItWasWritten() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    assertThat(correction(order, "SALE", 1, saleNumberOf(order), "AWB-2", UUID.randomUUID())).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.tracking_corrections SET to_number = 'AWB-9' WHERE order_id = ?",
            "UPDATE orders.tracking_corrections SET corrected_at = now() WHERE order_id = ?",
            "DELETE FROM orders.tracking_corrections WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(rowsOf(order)).isOne();
  }

  // Helpers.

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private String saleNumberOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT tracking_number FROM orders.ship_requests WHERE order_id = ?", String.class, order.id().value()));
  }

  private String replacementNumberOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT tracking_number FROM orders.replacement_ship_requests WHERE order_id = ?",
            String.class,
            order.id().value()));
  }

  private int correction(Placed order, String parcel, int position, String from, String to, UUID key) {
    return correction(order, parcel, position, from, to, key, parcel);
  }

  /** A row with this parcel, or with another word in its place. */
  private int correction(
      Placed order, String parcel, int position, String from, String to, UUID key, String written) {
    return database.update(
        """
        INSERT INTO orders.tracking_corrections
            (correction_key, order_id, parcel, position, from_number, to_number, corrected_by, corrected_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, now())
        """,
        key,
        order.id().value(),
        written,
        position,
        from,
        to,
        ADMIN.value());
  }

  private int rowsOf(Placed... orders) {
    int rows = 0;
    for (Placed order : orders) {
      rows +=
          Objects.requireNonNull(
              database.queryForObject(
                  "SELECT count(*) FROM orders.tracking_corrections WHERE order_id = ?",
                  Integer.class,
                  order.id().value()));
    }
    return rows;
  }
}
