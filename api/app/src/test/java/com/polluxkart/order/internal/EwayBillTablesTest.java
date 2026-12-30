package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for e-way bills (#431), whatever the program does: each statement is sent as
 * {@code pk_app}, the login of the running shop, straight to the database, unless it says {@code pk_migrator}, and
 * breaks one rule only. The orders are walked: of one phone at Rs 29,999, below the limit, or of two, at Rs 59,998,
 * above it. The ids are those of docs/design/test/issue-431-e-way-bills.md.
 */
@IntegrationTest
class EwayBillTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000431"));

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /** T1: the limit is one row of Rs 50,000, which the shop cannot change, and its owner only within Rs 1 to Rs 50,000. */
  @Test
  void theLimitIsOneRowThatOnlyAMigrationChanges() {
    assertThat(database.queryForList("SELECT from_paise FROM orders.eway_bill_rule", Long.class))
        .containsExactly(5_000_000L);

    for (String sql :
        List.of(
            "UPDATE orders.eway_bill_rule SET from_paise = 100",
            "DELETE FROM orders.eway_bill_rule",
            "INSERT INTO orders.eway_bill_rule (id) VALUES (false)")) {
      assertThatThrownBy(() -> database.update(sql)).as(sql).hasMessageContaining("permission denied");
    }

    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 5000001"))
        .contains("eway_bill_rule_from_range");
    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 99")).contains("eway_bill_rule_from_range");
    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 100")).isEmpty();
    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 5000000")).isEmpty();
    assertThat(TableOwner.tries("INSERT INTO orders.eway_bill_rule (id) VALUES (false)"))
        .contains("eway_bill_rule_one_row");
    assertThat(TableOwner.tries("INSERT INTO orders.eway_bill_rule DEFAULT VALUES")).contains("eway_bill_rule_pkey");
  }

  /**
   * T2: a request of a sale or of a replacement at or above the limit names its e-way bill, which then stands in the
   * table of numbers with its order; one below the limit needs none.
   */
  @Test
  void aParcelAboveTheLimitNamesItsEwayBill() {
    Placed packed = aboveTheLimit(OrderStatus.PACKED);
    assertThatThrownBy(() -> saleRequest(packed, null)).hasMessageContaining("ship_requests_eway_bill_needed");
    Placed due = aboveTheLimit(OrderStatus.REPLACEMENT_DUE);
    assertThatThrownBy(() -> replacementRequest(due, null))
        .hasMessageContaining("replacement_ship_requests_eway_bill_needed");
    assertThat(requestsOf(packed)).isZero();
    assertThat(numbersOf(due)).as("only the sale's").hasSize(1);

    String sales = TypedEwayBills.next();
    saleRequest(packed, sales);
    String replacements = TypedEwayBills.next();
    replacementRequest(due, replacements);
    assertThat(numbersOf(packed)).containsExactly(sales);
    assertThat(numbersOf(due)).contains(replacements).hasSize(2);

    Placed small = walk().at(OrderStatus.PACKED, false, shopper(), ADMIN);
    saleRequest(small, null);
    Placed smallDue = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    replacementRequest(smallDue, null);
    assertThat(requestsOf(small)).isOne();
  }

  /** T3: the database reads the one setting: with the limit lowered by its owner, a cheap parcel needs one too. */
  @Test
  void theDatabaseReadsTheOneSetting() {
    Placed small = walk().at(OrderStatus.PACKED, false, shopper(), ADMIN);
    String request =
        """
        INSERT INTO orders.ship_requests (order_id, request_key, courier_id, tracking_number, asked_by, asked_at)
        VALUES ('%s', gen_random_uuid(), gen_random_uuid(), 'AWB-T3', gen_random_uuid(), now())
        """
            .formatted(small.id().value());

    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 2999900; " + request))
        .contains("ship_requests_eway_bill_needed");
    assertThat(TableOwner.tries("UPDATE orders.eway_bill_rule SET from_paise = 3000000; " + request)).isEmpty();
    assertThat(TableOwner.tries(request)).isEmpty();
    assertThat(database.queryForObject("SELECT from_paise FROM orders.eway_bill_rule", Long.class))
        .as("each try was taken back")
        .isEqualTo(5_000_000L);
  }

  /** T4: a number is twelve digits, and one number names one parcel across both tables. */
  @Test
  void aNumberIsTwelveDigitsAndNamesOneParcel() {
    Placed packed = aboveTheLimit(OrderStatus.PACKED);
    Placed due = aboveTheLimit(OrderStatus.REPLACEMENT_DUE);
    for (String wrong : List.of("43100000001", "4310000000012", "43100000000A", "4310 0000 0001")) {
      assertThatThrownBy(() -> saleRequest(packed, wrong))
          .as(wrong)
          .hasMessageContaining("ship_requests_eway_bill_number_digits");
      assertThatThrownBy(() -> replacementRequest(due, wrong))
          .as(wrong)
          .hasMessageContaining("replacement_ship_requests_eway_bill_number_digits");
    }

    String number = TypedEwayBills.next();
    saleRequest(packed, number);
    assertThatThrownBy(() -> replacementRequest(due, number)).hasMessageContaining("eway_bill_numbers_pkey");
    Placed other = aboveTheLimit(OrderStatus.PACKED);
    assertThatThrownBy(() -> saleRequest(other, number)).hasMessageContaining("eway_bill_numbers_pkey");
    assertThat(requestsOf(other)).isZero();
  }

  /** T5: two transactions at once write one number into the two tables: the second waits for the first, and is refused. */
  @Test
  void twoTablesAtOnceKeepOneNumber() throws Exception {
    Placed packed = aboveTheLimit(OrderStatus.PACKED);
    Placed due = aboveTheLimit(OrderStatus.REPLACEMENT_DUE);
    String number = TypedEwayBills.next();
    CountDownLatch written = new CountDownLatch(1);
    ExecutorService two = Executors.newFixedThreadPool(2);
    try {
      Future<String> first =
          two.submit(
              () ->
                  refusalOf(
                      () ->
                          inOneTransaction(
                              () -> {
                                saleRequest(packed, number);
                                written.countDown();
                                sleep();
                              })));
      assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();
      Future<String> second = two.submit(() -> refusalOf(() -> inOneTransaction(() -> replacementRequest(due, number))));

      assertThat(first.get(60, TimeUnit.SECONDS)).isEmpty();
      assertThat(second.get(60, TimeUnit.SECONDS)).contains("eway_bill_numbers_pkey");
    } finally {
      two.shutdownNow();
      assertThat(two.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }
    assertThat(numbersOf(packed)).contains(number);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM orders.replacement_ship_requests WHERE order_id = ?",
                Integer.class,
                due.id().value()))
        .isZero();
  }

  /** T6: a number, once written, stays as it is. */
  @Test
  void aNumberStaysAsItWasWritten() {
    Placed packed = aboveTheLimit(OrderStatus.PACKED);
    String number = TypedEwayBills.next();
    saleRequest(packed, number);

    for (String sql :
        List.of(
            "UPDATE orders.eway_bill_numbers SET number = '431999999999' WHERE number = '" + number + "'",
            "DELETE FROM orders.eway_bill_numbers WHERE number = '" + number + "'",
            "UPDATE orders.ship_requests SET eway_bill_number = NULL WHERE eway_bill_number = '" + number + "'")) {
      assertThatThrownBy(() -> database.update(sql)).as(sql).hasMessageContaining("permission denied");
    }
    assertThat(numbersOf(packed)).containsExactly(number);
  }

  /** T7: a request of an order at the wrong status hears the rule of its status first, not the e-way bill's. */
  @Test
  void theRuleOfTheStatusComesFirst() {
    Placed confirmed = aboveTheLimit(OrderStatus.CONFIRMED);
    assertThatThrownBy(() -> saleRequest(confirmed, null)).hasMessageContaining("ship_requests_of_packed_orders");
    // Without a replacement, the row is written by hand: the helper copies the replacement's reservation.
    Placed delivered = aboveTheLimit(OrderStatus.DELIVERED);
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO orders.replacement_ship_requests
                        (order_id, request_key, courier_id, tracking_number, reservation_id, asked_by, asked_at)
                    VALUES (?, gen_random_uuid(), gen_random_uuid(), 'AGAIN-T7', gen_random_uuid(), ?, now())
                    """,
                    delivered.id().value(),
                    ADMIN.value()))
        .hasMessageContaining("replacement_ship_requests_of_due_orders");
  }

  /** An order of two phones paid online, Rs 59,998, walked to this status. */
  private Placed aboveTheLimit(OrderStatus status) {
    OrderWalk walk = walk();
    return walk.walked(walk.placedAt(shopper(), Instant.now(), 2, false, false), status, false, ADMIN);
  }

  private void saleRequest(Placed order, @Nullable String ewayBill) {
    ShipRequestRows.write(database, order.id(), ADMIN, ShipRequestRows.NO_COURIER, "AWB-" + order.number(), ewayBill);
  }

  private void replacementRequest(Placed order, @Nullable String ewayBill) {
    ReplacementShipRequestRows.write(
        database, order.id(), ADMIN, ShipRequestRows.NO_COURIER, "AGAIN-" + order.number(), ewayBill);
  }

  private int requestsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.ship_requests WHERE order_id = ?", Integer.class, order.id().value());
  }

  private List<String> numbersOf(Placed order) {
    return database.queryForList(
        "SELECT number FROM orders.eway_bill_numbers WHERE order_id = ? ORDER BY number",
        String.class,
        order.id().value());
  }

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private void inOneTransaction(Runnable statements) {
    new TransactionTemplate(transactions).executeWithoutResult(status -> statements.run());
  }

  /** The database's refusal, or an empty text when it worked. */
  private static String refusalOf(Runnable statements) {
    try {
      statements.run();
      return "";
    } catch (RuntimeException refused) {
      return String.valueOf(refused.getMessage());
    }
  }

  /** Long enough that the second transaction reaches the number while the first still holds it. */
  private static void sleep() {
    try {
      Thread.sleep(1_000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
