package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * mistake in the code tries, an attempt asks for its order's one amount, ends once, and is never deleted. And for
 * Razorpay's messages (#140): each is kept once as it came, what became of it is written once, and it goes only after
 * 90 days. And for the watch of payments that hang (#143): it is never forgotten, and one given up stays ended. The
 * ids are those of the test plans, docs/design/test/issue-138-create-razorpay-payment.md, issue-139-verify-payment.md,
 * issue-140-razorpay-webhooks.md and issue-143-payment-reconciliation.md.
 */
@IntegrationTest
class PaymentTablesTest {

  private static final long AMOUNT = 2_999_900L;

  @Autowired private JdbcTemplate database;
  @Autowired private PaymentEventCleanup cleanup;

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
        "payments_only_move_on",
        "UPDATE payment.payments SET status = 'CREATING', razorpay_order_id = NULL, ended_at = NULL WHERE id = ?",
        attempt);
    assertRefused(
        "payments_only_move_on",
        "UPDATE payment.payments SET status = 'CREATED', failure = NULL, razorpay_order_id = 'order_Qs9vE2kXb1T0aY' WHERE id = ?",
        other);
    assertRefused("payments_only_move_on", "UPDATE payment.payments SET razorpay_order_id = 'order_Qs9vE2kXb1T0aY' WHERE id = ?", attempt);
    // A change of an attempt at work that does not end it.
    assertRefused("payments_only_move_on", "UPDATE payment.payments SET status = 'CREATING' WHERE id = ?", begin(3, AMOUNT));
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
    String razorpayOrder = newId("order_");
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
    assertThat(TableOwner.tries(ends + ", amount_paise = 100" + where)).contains("payments_only_move_on");
    assertThat(TableOwner.tries(ends + ", started_at = now() - interval '1 day'" + where)).contains("payments_only_move_on");
    assertThat(TableOwner.tries(ends + ", attempt = 2" + where)).contains("payments_only_move_on");
    assertThat(
            TableOwner.tries(
                "UPDATE payment.payables SET attempts = attempts + 1, amount_paise = 100 WHERE order_id = '"
                    + order
                    + "'"))
        .contains("payables_count_up");
  }

  /** What each status holds, so that only the move itself can be refused. */
  private static final Map<String, String> HOLDS =
      Map.of(
          "CREATING", "",
          "CREATED", "razorpay_order_id = '%1$s', ended_at = coalesce(ended_at, now())",
          "NOT_CREATED", "failure = 'BUSY', ended_at = now()",
          "AUTHORIZED", "razorpay_payment_id = '%2$s'",
          "CAPTURED", "razorpay_payment_id = '%2$s', captured_at = now()",
          "MISMATCHED",
              "razorpay_payment_id = '%2$s', mismatch = 'AMOUNT', mismatch_paise = 1, mismatch_currency = 'INR',"
                  + " mismatch_at = now()");

  /** The way to each status. */
  private static final Map<String, List<String>> WAYS =
      Map.of(
          "CREATING", List.of(),
          "CREATED", List.of("CREATED"),
          "NOT_CREATED", List.of("NOT_CREATED"),
          "AUTHORIZED", List.of("CREATED", "AUTHORIZED"),
          "CAPTURED", List.of("CREATED", "CAPTURED"),
          "MISMATCHED", List.of("CREATED", "MISMATCHED"));

  private static final Set<String> MOVES =
      Set.of(
          "CREATING CREATED",
          "CREATING NOT_CREATED",
          "CREATED AUTHORIZED",
          "CREATED CAPTURED",
          "CREATED MISMATCHED",
          "AUTHORIZED CAPTURED",
          "AUTHORIZED MISMATCHED",
          "MISMATCHED CAPTURED");

  /** T8 of #139: of the 36 moves between two statuses, exactly the eight of the design. */
  @Test
  void anAttemptMovesOnlyAlongItsWays() {
    int number = 1;
    for (String from : WAYS.keySet()) {
      for (String to : WAYS.keySet()) {
        if (number == 10) {
          anAttemptIsAtWork();
          number = 1;
        }
        UUID id = at(from, ++number);
        if (MOVES.contains(from + " " + to)) {
          moved(id, to);
          assertThat(statusOf(id)).isEqualTo(to);
        } else {
          assertThatThrownBy(() -> moved(id, to))
              .as(from + " to " + to)
              .hasMessageContaining("payments_only_move_on");
          assertThat(statusOf(id)).isEqualTo(from);
        }
      }
    }
  }

  /** T9 of #139: each status after a payment has exactly the columns that it says. */
  @Test
  void aPaidAttemptHasWhatItSays() {
    UUID created = at("CREATED", 2);
    String payment = newId("pay_");
    assertRefused("payments_paid_has_its_payment", "UPDATE payment.payments SET status = 'AUTHORIZED' WHERE id = ?", created);
    assertRefused(
        "payments_captured_has_its_moment",
        "UPDATE payment.payments SET status = 'CAPTURED', razorpay_payment_id = '" + payment + "' WHERE id = ?",
        created);
    assertRefused(
        "payments_mismatch_says_what",
        "UPDATE payment.payments SET status = 'MISMATCHED', razorpay_payment_id = '" + payment + "' WHERE id = ?",
        created);
    assertRefused(
        "payments_mismatch_says_what",
        "UPDATE payment.payments SET status = 'MISMATCHED', mismatch = 'AMOUNT', razorpay_payment_id = '"
            + payment
            + "' WHERE id = ?",
        created);
    assertRefused(
        "payments_mismatch_known",
        "UPDATE payment.payments SET status = 'MISMATCHED', mismatch = 'COLOUR', mismatch_paise = 1,"
            + " mismatch_currency = 'INR', mismatch_at = now(), razorpay_payment_id = '"
            + payment
            + "' WHERE id = ?",
        created);
    for (String id : new String[] {"order_Qs9vE2kXb1T0aZ", "pay_Qs9vE2kXb1T0a", "pay_Qs9vE2kXb1T0aZ1", "pay_Qs9vE2-Xb1T0aZ"}) {
      assertRefused(
          "payments_razorpay_payment_form",
          "UPDATE payment.payments SET status = 'AUTHORIZED', razorpay_payment_id = '" + id + "' WHERE id = ?",
          created);
    }
    String paid = "UPDATE payment.payments SET status = 'AUTHORIZED', razorpay_payment_id = '" + payment + "' WHERE id = ?";
    database.update(paid, created);
    assertRefused("payments_razorpay_payment_once", paid, at("CREATED", 3));
  }

  /** T10 of #139: a later move leaves what was written before. */
  @Test
  void aLaterMoveChangesNothingThatWasWritten() {
    UUID mismatched = at("MISMATCHED", 2);
    String captured = "UPDATE payment.payments SET status = 'CAPTURED', captured_at = now()";
    for (String change :
        List.of(
            "razorpay_order_id = '" + newId("order_") + "'",
            "ended_at = now() + interval '1 day'",
            "mismatch = 'CURRENCY'",
            "mismatch_paise = 2",
            "mismatch_currency = 'USD'",
            "mismatch_at = now() + interval '1 day'",
            "mismatch = NULL, mismatch_paise = NULL, mismatch_currency = NULL, mismatch_at = NULL")) {
      assertRefused("payments_only_move_on", captured + ", " + change + " WHERE id = ?", mismatched);
    }
    database.update(captured + " WHERE id = ?", mismatched);
  }

  /** T11 of #140: the shop's role keeps a message, reads it, and writes once what became of it. */
  @Test
  void aMessageIsKeptReadAndHandledOnce() {
    String eventId = newId("evt_");
    UUID event = keep(eventId, "payment.captured", body(), 0);

    assertThat(database.queryForObject("SELECT razorpay_event_id FROM payment.payment_events WHERE id = ?", String.class, event))
        .isEqualTo(eventId);
    assertThat(database.update("UPDATE payment.payment_events SET outcome = 'SETTLED', handled_at = now() WHERE id = ?", event))
        .isEqualTo(1);
    assertThat(
            database.queryForObject(
                "SELECT body_sha256 = sha256(body) FROM payment.payment_events WHERE id = ?", Boolean.class, event))
        .as("the hash that the database works out")
        .isTrue();
  }

  /** T12 of #140: what came stays as it came, and what became of it is written once, with its moment. */
  @Test
  void aMessageStaysAsItCame() {
    UUID event = keep(newId("evt_"), "payment.captured", body(), 0);
    for (String change :
        List.of(
            "body = '\\x00'::bytea",
            "razorpay_event_id = '" + newId("evt_") + "'",
            "event = 'payment.failed'",
            "received_at = now() - interval '100 days'",
            "razorpay_payment_id = '" + newId("pay_") + "'",
            "razorpay_order_id = '" + newId("order_") + "'")) {
      assertThatThrownBy(() -> database.update("UPDATE payment.payment_events SET " + change + " WHERE id = ?", event))
          .as(change)
          .hasMessageContaining("permission denied");
      // The second door: the tables' owner, who may change every column, meets the trigger.
      assertThat(TableOwner.tries("UPDATE payment.payment_events SET " + change + " WHERE id = '" + event + "'"))
          .as(change)
          .contains("payment_events_keep_what_came");
    }
    assertThatThrownBy(() -> database.update("UPDATE payment.payment_events SET outcome = 'KEPT' WHERE id = ?", event))
        .hasMessageContaining("payment_events_outcome_has_its_moment");
    database.update("UPDATE payment.payment_events SET outcome = 'SETTLED', handled_at = now() WHERE id = ?", event);
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE payment.payment_events SET outcome = 'NOT_OURS', handled_at = now() WHERE id = ?", event))
        .hasMessageContaining("payment_events_keep_what_came");
    assertThatThrownBy(
            () -> database.update("UPDATE payment.payment_events SET handled_at = now() + interval '1 day' WHERE id = ?", event))
        .hasMessageContaining("payment_events_keep_what_came");
    UUID other = keep(newId("evt_"), "payment.captured", body(), 0);
    assertThatThrownBy(
            () -> database.update("UPDATE payment.payment_events SET outcome = 'SOLD', handled_at = now() WHERE id = ?", other))
        .hasMessageContaining("payment_events_outcome_known");
  }

  /** T13 of #140: once under its event id, once as its bytes, and only Razorpay's forms. */
  @Test
  void aMessageIsKeptOnceAndInRazorpaysForms() {
    String eventId = newId("evt_");
    byte[] body = body();
    keep(eventId, "payment.captured", body, 0);

    assertThatThrownBy(() -> keep(eventId, "payment.captured", body(), 0)).hasMessageContaining("payment_events_event_id_once");
    assertThatThrownBy(() -> keep(newId("evt_"), "payment.captured", body, 0)).hasMessageContaining("payment_events_body_once");
    assertThatThrownBy(() -> keep(null, null, body, 0)).hasMessageContaining("payment_events_body_once");
    for (String id : new String[] {"evt_short", "pay_Qs9vE2kXb1T0aZ", newId("evt_") + "1", "evt_Qs9vE2kXb1T0a-"}) {
      assertThatThrownBy(() -> keep(id, "payment.captured", body(), 0)).hasMessageContaining("payment_events_event_id_form");
    }
    for (String event : new String[] {"payment", "Payment.Captured", "payment captured", "payment." + "a".repeat(60)}) {
      assertThatThrownBy(() -> keep(newId("evt_"), event, body(), 0)).hasMessageContaining("payment_events_event_form");
    }
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO payment.payment_events (body, razorpay_payment_id, received_at) VALUES (?, 'pay_short', now())",
                    (Object) body()))
        .hasMessageContaining("payment_events_payment_form");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO payment.payment_events (body, razorpay_order_id, received_at) VALUES (?, 'order_short', now())",
                    (Object) body()))
        .hasMessageContaining("payment_events_order_form");
    assertThatThrownBy(() -> keep(newId("evt_"), "payment.captured", new byte[131_073], 0))
        .hasMessageContaining("payment_events_body_size");
  }

  /** T14 of #140: a message goes after 90 days, by the database's own clock, and never earlier. */
  @Test
  void aMessageGoesOnlyAfterNinetyDays() {
    UUID young = keep(newId("evt_"), "payment.captured", body(), 10);
    UUID old = keep(newId("evt_"), "payment.captured", body(), 91);

    assertThatThrownBy(() -> database.update("DELETE FROM payment.payment_events WHERE id = ?", young))
        .hasMessageContaining("payment_events_forget_late");
    assertThat(database.update("DELETE FROM payment.payment_events WHERE id = ?", old)).isEqualTo(1);
    assertThat(TableOwner.tries("DELETE FROM payment.payment_events WHERE id = '" + young + "'"))
        .contains("payment_events_forget_late");
  }

  /** C1 of #140: the daily job deletes what is older than 90 days, and nothing younger. */
  @Test
  void theDailyJobForgetsOnlyOldMessages() {
    UUID kept = keep(newId("evt_"), "payment.captured", body(), 89);
    UUID gone = keep(newId("evt_"), "payment.captured", body(), 91);

    assertThat(cleanup.run()).isPositive();
    assertThat(cleanup.name()).isEqualTo("payment_event_cleanup");

    assertThat(database.queryForList("SELECT id FROM payment.payment_events WHERE id IN (?, ?)", UUID.class, kept, gone))
        .containsExactly(kept);
  }

  /**
   * T1 of #143: the shop's role never forgets that an attempt was watched, and changes only its moments. Every row of
   * these tests stays at infinity: the jobs of other tests take every row that is due, and this attempt has no
   * Razorpay order to ask about.
   */
  @Test
  void theShopsRoleKeepsEveryWatch() {
    database.update("INSERT INTO payment.attempt_checks (attempt_id, next_check_at) VALUES (?, 'infinity')", attempt);

    for (String change :
        List.of(
            "DELETE FROM payment.attempt_checks WHERE attempt_id = ?",
            "UPDATE payment.attempt_checks SET attempt_id = gen_random_uuid() WHERE attempt_id = ?")) {
      assertThatThrownBy(() -> database.update(change, attempt))
          .as(change)
          .isInstanceOf(DataAccessException.class)
          .hasMessageContaining("permission denied");
    }
    assertThat(
            database.update(
                "UPDATE payment.attempt_checks SET next_check_at = 'infinity', stuck_since = NULL WHERE attempt_id = ?",
                attempt))
        .isOne();
  }

  /** T2 of #143: a watch that was given up stays ended, also for the tables' owner. */
  @Test
  void aWatchThatWasGivenUpStaysEnded() {
    database.update("INSERT INTO payment.attempt_checks (attempt_id, next_check_at) VALUES (?, 'infinity')", attempt);
    database.update("UPDATE payment.attempt_checks SET given_up_at = now() WHERE attempt_id = ?", attempt);

    for (String change :
        List.of(
            "next_check_at = now()",
            "next_check_at = '-infinity'",
            "stuck_since = now(), next_check_at = now()",
            "given_up_at = NULL",
            "given_up_at = now() + interval '1 day'")) {
      String update = "UPDATE payment.attempt_checks SET " + change + " WHERE attempt_id = ";
      assertThatThrownBy(() -> database.update(update + "?", attempt))
          .as(change)
          .hasMessageContaining("attempt_checks_given_up_stays");
      assertThat(TableOwner.tries(update + "'" + attempt + "'")).as(change).contains("attempt_checks_given_up_stays");
    }
    assertThat(
            database.queryForObject(
                "SELECT given_up_at IS NOT NULL AND next_check_at = 'infinity' FROM payment.attempt_checks"
                    + " WHERE attempt_id = ?",
                Boolean.class,
                attempt))
        .isTrue();
  }

  /** T3 of #143: a watch given up has ended: no next look, and not stuck. */
  @Test
  void aWatchGivenUpHasEnded() {
    for (String row :
        List.of(
            "(?, now(), NULL, now())",
            "(?, '-infinity', NULL, now())",
            "(?, 'infinity', now(), now())")) {
      assertThatThrownBy(
              () ->
                  database.update(
                      "INSERT INTO payment.attempt_checks (attempt_id, next_check_at, stuck_since, given_up_at)"
                          + " VALUES "
                          + row,
                      attempt))
          .as(row)
          .hasMessageContaining("attempt_checks_given_up_ends");
    }
    database.update(
        "INSERT INTO payment.attempt_checks (attempt_id, next_check_at, stuck_since) VALUES (?, 'infinity', now())",
        attempt);
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE payment.attempt_checks SET given_up_at = now() WHERE attempt_id = ?", attempt))
        .hasMessageContaining("attempt_checks_given_up_ends");
  }

  /** A message as the shop keeps it, this many days ago. */
  private UUID keep(String eventId, String event, byte[] body, int daysAgo) {
    return database.queryForObject(
        """
        INSERT INTO payment.payment_events (razorpay_event_id, event, body, received_at)
        VALUES (?, ?, ?, now() - make_interval(days => ?)) RETURNING id
        """,
        UUID.class,
        eventId,
        event,
        body,
        daysAgo);
  }

  /** Bytes that no other message has. */
  private static byte[] body() {
    return ("{\"event\":\"payment.captured\",\"n\":\"" + UUID.randomUUID() + "\"}").getBytes(StandardCharsets.UTF_8);
  }

  /** An attempt that was moved to this status, along its way. */
  private UUID at(String status, int number) {
    UUID id = begin(number, AMOUNT);
    WAYS.get(status).forEach(step -> moved(id, step));
    return id;
  }

  private void moved(UUID id, String to) {
    String holds = HOLDS.get(to).formatted(newId("order_"), newId("pay_"));
    // An attempt that has its Razorpay order keeps it.
    String kept = holds.replaceAll("razorpay_order_id = ('[^']+')", "razorpay_order_id = coalesce(razorpay_order_id, $1)");
    database.update(
        "UPDATE payment.payments SET status = '" + to + "'" + (kept.isEmpty() ? "" : ", " + kept) + " WHERE id = ?", id);
  }

  private String statusOf(UUID id) {
    return database.queryForObject("SELECT status FROM payment.payments WHERE id = ?", String.class, id);
  }

  /** An id as Razorpay writes them, new each time: the tests of this class share one database. */
  private static String newId(String prefix) {
    return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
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
