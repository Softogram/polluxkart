package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The rules that the database keeps for payment attempts (#138), as the running shop's role meets them: whatever a
 * mistake in the code tries, an attempt asks for its order's one amount, ends once, and is never deleted. The ids are
 * those of the test plan, docs/design/test/issue-138-create-razorpay-payment.md.
 */
@IntegrationTest
class PaymentTablesTest {

  private static final long AMOUNT = 2_999_900L;

  @Autowired private JdbcTemplate database;

  private UUID order;
  private UUID attempt;

  @BeforeEach
  void anAttemptIsAtWork() {
    order = UUID.randomUUID();
    database.update(
        "INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at) VALUES (?, ?, 'INR', now())",
        order,
        AMOUNT);
    attempt = begin(1, AMOUNT);
  }

  /** T1: the shop's role deletes nothing, and changes nothing of an attempt that is not its status. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "DELETE FROM payment.payments WHERE id = ?",
        "DELETE FROM payment.payables WHERE order_id = (SELECT order_id FROM payment.payments WHERE id = ?)",
        "UPDATE payment.payments SET amount_paise = 100 WHERE id = ?",
        "UPDATE payment.payments SET order_id = gen_random_uuid() WHERE id = ?",
        "UPDATE payment.payments SET attempt = 2 WHERE id = ?",
        "UPDATE payment.payments SET idempotency_key = gen_random_uuid() WHERE id = ?",
        "UPDATE payment.payments SET started_at = now() WHERE id = ?",
        "UPDATE payment.payables SET amount_paise = 100 WHERE order_id = (SELECT order_id FROM payment.payments WHERE id = ?)"
      })
  void theShopsRoleChangesNoMore(String change) {
    assertThatThrownBy(() -> database.update(change, attempt))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** T2: an attempt ends once, from CREATING. */
  @Test
  void anAttemptEndsOnce() {
    database.update(
        "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = ?, ended_at = now() WHERE id = ?",
        "order_Qs9vE2kXb1T0aZ",
        attempt);
    UUID other = begin(2, AMOUNT);
    database.update(
        "UPDATE payment.payments SET status = 'NOT_CREATED', failure = 'BUSY', ended_at = now() WHERE id = ?", other);

    assertRefused(
        "payments_end_once",
        "UPDATE payment.payments SET status = 'CREATING', razorpay_order_id = NULL, ended_at = NULL WHERE id = ?",
        attempt);
    assertRefused(
        "payments_end_once",
        "UPDATE payment.payments SET status = 'CREATED', failure = NULL, razorpay_order_id = 'order_Qs9vE2kXb1T0aY' WHERE id = ?",
        other);
    assertRefused("payments_end_once", "UPDATE payment.payments SET razorpay_order_id = 'order_Qs9vE2kXb1T0aY' WHERE id = ?", attempt);
    // A change of an attempt at work that does not end it.
    assertRefused("payments_end_once", "UPDATE payment.payments SET status = 'CREATING' WHERE id = ?", begin(3, AMOUNT));
  }

  /** T3: each status has exactly the columns that it says. */
  @Test
  void eachStatusHasItsColumns() {
    assertRefused(
        "payments_created_has_its_order",
        "UPDATE payment.payments SET status = 'CREATED', ended_at = now() WHERE id = ?",
        attempt);
    assertRefused(
        "payments_not_created_says_why",
        "UPDATE payment.payments SET status = 'NOT_CREATED', ended_at = now() WHERE id = ?",
        attempt);
    // An attempt that is still at work has heard nothing. The trigger refuses such a change first, so the rule is
    // checked where nothing comes before it: a new row.
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO payment.payments
                           (order_id, attempt, idempotency_key, amount_paise, currency, status, razorpay_order_id, started_at)
                    VALUES (?, 2, gen_random_uuid(), ?, 'INR', 'CREATING', 'order_Qs9vE2kXb1T0aZ', now())
                    """,
                    order,
                    AMOUNT))
        .hasMessageContaining("payments_creating_has_nothing");
  }

  /** T4: an attempt asks for exactly its order's amount. */
  @Test
  void anAttemptAsksForItsOrdersAmount() {
    assertThatThrownBy(() -> begin(2, AMOUNT - 1))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("payments_amount_of_the_order");
  }

  /** T5: the forms and ranges of the columns. */
  @Test
  void theColumnsKeepTheirForms() {
    for (String id :
        new String[] {"pay_Qs9vE2kXb1T0aZ", "order_Qs9vE2kXb1T0a", "order_Qs9vE2kXb1T0aZ1", "order_Qs9vE2-Xb1T0aZ"}) {
      assertRefused(
          "payments_razorpay_order_form",
          "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = '" + id + "', ended_at = now() WHERE id = ?",
          attempt);
    }
    assertThatThrownBy(() -> begin(0, AMOUNT)).hasMessageContaining("payments_attempt_range");
    assertThatThrownBy(() -> begin(11, AMOUNT)).hasMessageContaining("payments_attempt_range");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at) VALUES (?, 99, 'INR', now())",
                    UUID.randomUUID()))
        .hasMessageContaining("payables_amount_range");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at) VALUES (?, 100, 'USD', now())",
                    UUID.randomUUID()))
        .hasMessageContaining("payables_currency_inr");
    assertThatThrownBy(
            () -> database.update("UPDATE payment.payables SET attempts = attempts + 2 WHERE order_id = ?", order))
        .hasMessageContaining("payables_count_up");
  }

  /** T6: one number, one key and one Razorpay order for each attempt of an order. */
  @Test
  void eachAttemptHasItsOwnNumberKeyAndRazorpayOrder() {
    assertThatThrownBy(() -> begin(1, AMOUNT)).hasMessageContaining("payments_attempt_once");
    UUID key = database.queryForObject("SELECT idempotency_key FROM payment.payments WHERE id = ?", UUID.class, attempt);
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO payment.payments
                           (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
                    VALUES (?, 2, ?, ?, 'INR', 'CREATING', now())
                    """,
                    order,
                    key,
                    AMOUNT))
        .hasMessageContaining("payments_key_once");
    // An id of its own: the tests of this class share one database.
    String razorpayOrder = "order_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
    String created =
        "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = '"
            + razorpayOrder
            + "', ended_at = now() WHERE id = ?";
    database.update(created, attempt);
    assertRefused("payments_razorpay_order_once", created, begin(2, AMOUNT));
  }

  /** T7: the rules stand behind the rights of the shop: the tables' owner, who may change every column, meets them. */
  @Test
  void theTablesOwnerMeetsTheSameRules() {
    // Each change ends the attempt as the shop does, so only the column that it changes besides can be refused.
    String ends = "UPDATE payment.payments SET status = 'NOT_CREATED', failure = 'BUSY', ended_at = now()";
    String where = " WHERE id = '" + attempt + "'";

    assertThat(TableOwner.tries(ends + where)).isEmpty();
    assertThat(TableOwner.tries(ends + ", amount_paise = 100" + where)).contains("payments_end_once");
    assertThat(TableOwner.tries(ends + ", started_at = now() - interval '1 day'" + where)).contains("payments_end_once");
    assertThat(TableOwner.tries(ends + ", attempt = 2" + where)).contains("payments_end_once");
    assertThat(
            TableOwner.tries(
                "UPDATE payment.payables SET attempts = attempts + 1, amount_paise = 100 WHERE order_id = '"
                    + order
                    + "'"))
        .contains("payables_count_up");
  }

  private UUID begin(int number, long amount) {
    return database.queryForObject(
        """
        INSERT INTO payment.payments (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
        VALUES (?, ?, gen_random_uuid(), ?, 'INR', 'CREATING', ?) RETURNING id
        """,
        UUID.class,
        order,
        number,
        amount,
        Timestamp.from(Instant.now()));
  }

  private void assertRefused(String rule, String change, UUID id) {
    assertThatThrownBy(() -> database.update(change, id))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining(rule);
    assertThat(database.queryForObject("SELECT count(*) FROM payment.payments WHERE id = ?", Integer.class, id))
        .isEqualTo(1);
  }
}
