package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Returning.assertAsked;
import static com.polluxkart.order.internal.Returning.assertDeclined;
import static com.polluxkart.order.internal.Returning.dayOf;
import static com.polluxkart.order.internal.Shipping.append;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Returning.Facts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * A return asked for, and declined (#151), over the addresses of the admin's page of an order, with orders placed
 * through the checkout, shipped and delivered by the admin's addresses. What follows each move, the email, runs after
 * it, so every check of it waits for the listeners. The ids are those of docs/design/test/issue-151-returns.md.
 */
@IntegrationTest
class ReturnsTest {

  private static final List<String> DELIVERED_IN_CASH =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN", "SHIPPED DELIVERED ADMIN");

  private static final String SAID = "The screen had a crack when the box was opened.";
  private static final String WHY_NOT = "The seal is broken and the screen has a deep scratch.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Clock clock;

  private Returning returning;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    returning = new Returning(shop, people, port);
    cancelling = returning.cancelling;
    shopper = cancelling.shopper();
    admin = returning.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    returning.tidyUp();
  }

  /**
   * R1: an admin records a return of a delivered order in cash: one move by the admin with its audit entry, its
   * reason and the note for the shop, one email that names the reason, and nothing else changes: no money, no stock,
   * no credit note.
   */
  @Test
  void aReturnAskedForIsRecordedWithItsReason() {
    Placed order = returning.deliveredInCash(shopper);
    Facts before = returning.factsOf(order);

    JsonNode asked = assertAsked(returning.ask(order, "DAMAGED", SAID, UUID.randomUUID()), order);

    Instant at = Instant.parse(asked.required("askedAt").asString());
    assertThat(returning.factsOf(order))
        .isEqualTo(
            new Facts(
                "RETURN_REQUESTED",
                "COD_PENDING",
                append(DELIVERED_IN_CASH, "DELIVERED RETURN_REQUESTED ADMIN"),
                List.of("DAMAGED"),
                before.stock(),
                List.of(),
                List.of(),
                1,
                0));
    assertThat(before.stock()).isEqualTo("CONSUMED");
    UUID move = returning.movesTo(order, "RETURN_REQUESTED").getFirst();
    Map<String, Object> row =
        database.queryForMap("SELECT actor_id, note, reason, at FROM orders.order_status_history WHERE id = ?", move);
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("note")).isEqualTo(SAID);
    assertThat(row.get("reason")).as("the history's reason is a cancel's").isNull();
    assertThat(((Timestamp) row.get("at")).toInstant()).isEqualTo(at);
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> database.queryForObject("SELECT count(*) = 1 FROM audit.audit_log WHERE id = ?", Boolean.class, move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    OutgoingEmail email = returning.askedEmailOf(move);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("We have your request to return order " + order.number());
    assertThat(email.text())
        .startsWith("You asked us to return your order " + order.number() + ", because it arrived damaged.\n\n")
        .contains("You pay nothing for that.", "Galaxy A56", "/account/orders/" + order.number())
        .as("the note is for the shop")
        .doesNotContain(SAID);
    assertThat(cancelling.published("order.return_requested_email", order)).isOne();
  }

  /** R2: each of the owner's three reasons is kept as itself, and the shopper's email says it. */
  @Test
  void eachReasonIsKeptAndTold() {
    Map<String, String> told =
        Map.of(
            "DAMAGED", "because it arrived damaged.",
            "FAULTY", "because it does not work as it should.",
            "WRONG_ITEM", "because it is not what you ordered.");
    for (var reason : told.entrySet()) {
      Placed order = returning.deliveredInCash(shopper);

      assertAsked(returning.ask(order, reason.getKey(), null, UUID.randomUUID()), order);

      assertThat(returning.factsOf(order).asked()).containsExactly(reason.getKey());
      UUID move = returning.movesTo(order, "RETURN_REQUESTED").getFirst();
      assertThat(returning.askedEmailOf(move).text()).as(reason.getKey()).contains(reason.getValue());
      JsonNode read = returning.adminRead(order).required("returnAsked");
      assertThat(read.required("reason").asString()).isEqualTo(reason.getKey());
    }
  }

  /**
   * R3: the same press again gets the first answer and changes nothing. The same key with another reason or another
   * note, or the key of another move, is refused.
   */
  @Test
  void aReturnAskedForTwiceGetsItsFirstAnswer() {
    Placed order = returning.deliveredInCash(shopper);
    UUID key = UUID.randomUUID();
    Answer first = returning.ask(order, "FAULTY", SAID, key);
    assertAsked(first, order);
    Facts asked = returning.factsOf(order);

    Answer again = returning.ask(order, "FAULTY", SAID, key);

    assertAsked(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(returning.factsOf(order)).isEqualTo(asked);
    assertThat(asked.askedEmails()).isOne();
    assertRefused(returning.ask(order, "DAMAGED", SAID, key), 400, "move_key_reused");
    assertRefused(returning.ask(order, "FAULTY", "Another note.", key), 400, "move_key_reused");
    assertRefused(returning.ask(order, "FAULTY", null, key), 400, "move_key_reused");
    UUID delivery = deliveryKeyOf(order);
    assertRefused(returning.ask(order, "FAULTY", SAID, delivery), 400, "move_key_reused");
    assertThat(returning.factsOf(order)).isEqualTo(asked);
    assertThat(cancelling.published("order.return_requested_email", order)).isOne();
  }

  /**
   * R4: a return is asked for only of a delivered order, as the page saw it: another status, an order that was not
   * delivered since the page showed it so, or a number that no order has, changes nothing.
   */
  @Test
  void aReturnIsAskedForOnlyOfADeliveredOrder() {
    Placed shipped = returning.delivering.shippedInCash(shopper);
    Facts before = returning.factsOf(shipped);

    for (String from : List.of("PENDING_PAYMENT", "CONFIRMED", "PACKED", "SHIPPED", "RTO", "RETURN_REQUESTED", "RETURNED", "CANCELLED")) {
      assertRefused(Returning.ask(admin, shipped.number(), from, "DAMAGED", null, key()), 409, "illegal_transition");
    }
    assertRefused(returning.ask(shipped, "DAMAGED", null, UUID.randomUUID()), 409, "order_status_changed");
    assertRefused(Returning.ask(admin, "PK0001-99999", "DELIVERED", "DAMAGED", null, key()), 404, "order_not_found");

    assertThat(returning.factsOf(shipped)).isEqualTo(before);
    assertThat(returning.movesOf(shipped)).doesNotContain("RETURN_REQUESTED");
  }

  /** R5: a body without its status or its reason, an unknown reason, a long note, or no key is a field error. */
  @Test
  void aRequestWithoutItsFieldsOrItsKeyChangesNothing() {
    Placed order = returning.deliveredInCash(shopper);
    Facts before = returning.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/return-request";
    Browser browser = admin.browser();

    List<Answer> answers =
        List.of(
            Returning.ask(admin, order.number(), null, "DAMAGED", null, key()),
            Returning.ask(admin, order.number(), "DELIVERED", null, null, key()),
            Returning.ask(admin, order.number(), "DELIVERED", "CHANGED_MIND", null, key()),
            Returning.ask(admin, order.number(), "ARRIVED", "DAMAGED", null, key()),
            Returning.ask(admin, order.number(), "DELIVERED", "DAMAGED", "x".repeat(501), key()),
            browser.post(path, Map.of("from", "DELIVERED", "reason", "DAMAGED")),
            browser.postOnce(path, "not-a-key", Map.of("from", "DELIVERED", "reason", "DAMAGED")));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(answers.get(1).body()).contains("reason");
    assertThat(returning.factsOf(order)).isEqualTo(before);
  }

  /** R6: only an admin who entered the code records a return or declines one. */
  @Test
  void onlyAnAdminWithTheCodeRecordsOrDeclinesAReturn() {
    Placed delivered = returning.deliveredInCash(shopper);
    Placed asked = returning.deliveredInCash(shopper);
    assertAsked(returning.ask(asked, "DAMAGED", null, UUID.randomUUID()), asked);
    Facts deliveredBefore = returning.factsOf(delivered);
    Facts askedBefore = returning.factsOf(asked);

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Returning.ask(who, delivered.number(), "DELIVERED", "DAMAGED", null, key()).status()).isEqualTo(403);
      assertThat(Returning.decline(who, asked.number(), "RETURN_REQUESTED", WHY_NOT, key()).status()).isEqualTo(403);
    }
    Browser nobody = new Browser(port);
    assertThat(
            nobody
                .postOnce(
                    "/api/v1/admin/orders/" + delivered.number() + "/return-request",
                    key(),
                    Map.of("from", "DELIVERED", "reason", "DAMAGED"))
                .status())
        .isEqualTo(401);
    assertThat(
            nobody
                .postOnce(
                    "/api/v1/admin/orders/" + asked.number() + "/return-decline",
                    key(),
                    Map.of("from", "RETURN_REQUESTED", "note", WHY_NOT))
                .status())
        .isEqualTo(401);
    assertThat(returning.factsOf(delivered)).isEqualTo(deliveredBefore);
    assertThat(returning.factsOf(asked)).isEqualTo(askedBefore);
  }

  /**
   * R7: the window is days of India, from the day of delivery. An order delivered today may be asked to return until
   * the last moment of the seventh day after it, in India, and no longer from the first moment of the eighth: then the
   * admin's answer no longer offers it, and the shopper's page names no last day. Since #455 a delivery is never
   * written on a day before its parcel left, so the shop is moved forward to those moments instead, as a shop that runs
   * then would be.
   */
  @Test
  void theWindowEndsWithItsLastDayInIndia() {
    Placed lastDay = returning.deliveredInCash(shopper);
    Placed over = returning.deliveredInCash(shopper);
    LocalDate last = returning.delivering.deliveredOnOf(lastDay).plusDays(7);
    Clock lastMoment = justBefore(last.plusDays(1));
    Clock nextDay = startOf(returning.delivering.deliveredOnOf(over).plusDays(8));

    assertThat(returning.adminRead(lastDay).required("returnLastDay").asString()).isEqualTo(last.toString());
    AdminOrder.Returns open = windowsAt(lastMoment).stateOf(shown(lastDay));
    assertThat(open.window().lastDay()).isEqualTo(last);
    assertThat(open.open()).isTrue();
    assertThat(windowsAt(lastMoment).lastDayOpenNow(shown(lastDay))).isEqualTo(last);
    AdminOrder.Returns closed = windowsAt(nextDay).stateOf(shown(over));
    assertThat(closed.open()).as("the admin's answer no longer offers it").isFalse();
    assertThat(windowsAt(nextDay).lastDayOpenNow(shown(over))).isNull();
    Facts before = returning.factsOf(over);
    UserId who = new UserId(admin.id());

    assertThat(
            refusal(
                () ->
                    returnsAt(lastMoment, 7)
                        .ask(who, lastDay.number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID())))
        .isNull();
    assertThat(
            refusal(
                () ->
                    returnsAt(nextDay, 7)
                        .ask(who, over.number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID())))
        .isEqualTo(OrderErrorCode.RETURN_WINDOW_OVER);

    assertThat(returning.factsOf(over)).isEqualTo(before);
    assertThat(returning.factsOf(lastDay).status()).isEqualTo("RETURN_REQUESTED");
  }

  /**
   * R8: the window is about a new request. A key that asked within it gets its first answer after it ended too, and a
   * new key then is refused; the shop's setting of the days counts.
   */
  @Test
  void aKeyThatAskedInTheWindowIsAnsweredAfterIt() {
    Placed order = returning.deliveredInCash(shopper);
    UUID key = UUID.randomUUID();
    JsonNode first = assertAsked(returning.ask(order, "WRONG_ITEM", null, key), order);
    Placed other = returning.deliveredInCash(shopper);
    AdminReturns late = returnsAt(Clock.offset(clock, Duration.ofDays(9)), 7);
    UserId who = new UserId(admin.id());

    Moved again = late.ask(who, order.number(), OrderStatus.DELIVERED, ReturnReason.WRONG_ITEM, null, key);

    assertThat(again.at()).isEqualTo(Instant.parse(first.required("askedAt").asString()));
    assertThat(returning.factsOf(order).asked()).containsExactly("WRONG_ITEM");
    assertThat(refusal(() -> late.ask(who, other.number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID())))
        .isEqualTo(OrderErrorCode.RETURN_WINDOW_OVER);
    assertThat(refusal(() -> returnsAt(clock, 1).ask(who, other.number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID())))
        .as("one day is still open today")
        .isNull();
    assertThat(
            refusal(
                () ->
                    returnsAt(Clock.offset(clock, Duration.ofDays(2)), 1)
                        .ask(who, returning.deliveredInCash(shopper).number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID())))
        .as("one day is over the day after next")
        .isEqualTo(OrderErrorCode.RETURN_WINDOW_OVER);
  }

  /**
   * R9: an admin declines a return with the reason, which the shopper reads in an email: the order is delivered again,
   * the move keeps the reason as its note, and nothing else changes. The window still counts from the first delivery.
   */
  @Test
  void aDeclinedReturnIsDeliveredAgainAndTheShopperReadsWhy() {
    Placed order = returning.deliveredInCash(shopper);
    String lastDay = returning.adminRead(order).required("returnLastDay").asString();
    assertAsked(returning.ask(order, "DAMAGED", SAID, UUID.randomUUID()), order);
    assertThat(returning.movesOf(order))
        .as("a return of an order in cash is accepted once its cash is recorded (#401)")
        .containsExactly("DELIVERED");

    JsonNode declined = assertDeclined(returning.decline(order, "  " + WHY_NOT + "\n", UUID.randomUUID()), order);

    Facts facts = returning.factsOf(order);
    assertThat(facts)
        .isEqualTo(
            new Facts(
                "DELIVERED",
                "COD_PENDING",
                append(append(DELIVERED_IN_CASH, "DELIVERED RETURN_REQUESTED ADMIN"), "RETURN_REQUESTED DELIVERED ADMIN"),
                List.of("DAMAGED"),
                "CONSUMED",
                List.of(),
                List.of(),
                1,
                1));
    UUID move = returning.movesTo(order, "DELIVERED").getLast();
    Map<String, Object> row = database.queryForMap("SELECT actor_id, note, at FROM orders.order_status_history WHERE id = ?", move);
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("note")).isEqualTo(WHY_NOT);
    assertThat(((Timestamp) row.get("at")).toInstant())
        .isEqualTo(Instant.parse(declined.required("declinedAt").asString()));
    OutgoingEmail email = returning.declinedEmailOf(move);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("We could not accept the return of order " + order.number());
    assertThat(email.text())
        .startsWith("We could not accept the return of your order " + order.number() + ".\n\nWhy: " + WHY_NOT + "\n\n")
        .doesNotContain(SAID);
    JsonNode read = returning.adminRead(order);
    assertThat(read.required("returnAsked").isNull()).isTrue();
    assertThat(read.required("returnLastDay").asString()).as("from the first delivery").isEqualTo(lastDay);
    assertThat(returning.movesOf(order)).containsExactly("RETURN_REQUESTED");
    assertThat(read.required("mayRecordCash").asBoolean()).as("its cash is still to be recorded").isTrue();
  }

  /**
   * R10: a return is declined only with a reason, only while the order waits for it, and the same press again gets
   * the first answer.
   */
  @Test
  void aReturnIsDeclinedOnlyWithAReasonAndOnce() {
    Placed order = returning.deliveredInCash(shopper);
    assertAsked(returning.ask(order, "FAULTY", null, UUID.randomUUID()), order);
    Facts asked = returning.factsOf(order);

    assertRefused(returning.decline(order, null, UUID.randomUUID()), 400, "move_note_needed");
    assertRefused(returning.decline(order, " \n ", UUID.randomUUID()), 400, "move_note_needed");
    assertThat(Returning.decline(admin, order.number(), "RETURN_REQUESTED", "x".repeat(501), key()).status()).isEqualTo(400);
    for (String from : List.of("DELIVERED", "SHIPPED", "RETURNED", "CANCELLED")) {
      assertRefused(Returning.decline(admin, order.number(), from, WHY_NOT, key()), 409, "illegal_transition");
    }
    assertRefused(Returning.decline(admin, "PK0001-99999", "RETURN_REQUESTED", WHY_NOT, key()), 404, "order_not_found");
    assertThat(returning.factsOf(order)).isEqualTo(asked);

    UUID key = UUID.randomUUID();
    Answer first = returning.decline(order, WHY_NOT, key);
    assertDeclined(first, order);
    Facts declined = returning.factsOf(order);
    Answer again = returning.decline(order, WHY_NOT, key);

    assertThat(again.body()).isEqualTo(first.body());
    assertThat(returning.factsOf(order)).isEqualTo(declined);
    assertRefused(returning.decline(order, "Another reason.", key), 400, "move_key_reused");
    assertRefused(returning.decline(order, WHY_NOT, UUID.randomUUID()), 409, "order_status_changed");
    assertThat(declined.declinedEmails()).isOne();
    assertThat(cancelling.published("order.return_declined_email", order)).isOne();
  }

  /**
   * R11: a declined return may be asked for again within the window: a second request with its own reason and its
   * own email, and the admin's answer names the newest.
   */
  @Test
  void aDeclinedReturnMayBeAskedForAgain() {
    Placed order = returning.deliveredInCash(shopper);
    assertAsked(returning.ask(order, "DAMAGED", null, UUID.randomUUID()), order);
    assertDeclined(returning.decline(order, WHY_NOT, UUID.randomUUID()), order);

    JsonNode again = assertAsked(returning.ask(order, "FAULTY", "It does not turn on now.", UUID.randomUUID()), order);

    Facts facts = returning.factsOf(order);
    assertThat(facts.asked()).containsExactly("DAMAGED", "FAULTY");
    assertThat(facts.askedEmails()).isEqualTo(2);
    assertThat(facts.declinedEmails()).isOne();
    List<UUID> moves = returning.movesTo(order, "RETURN_REQUESTED");
    assertThat(moves).hasSize(2);
    assertThat(returning.askedEmailOf(moves.getLast()).text()).contains("because it does not work as it should.");
    JsonNode read = returning.adminRead(order).required("returnAsked");
    assertThat(read.required("reason").asString()).isEqualTo("FAULTY");
    assertThat(read.required("askedAt").asString()).isEqualTo(again.required("askedAt").asString());
    assertThat(cancelling.published("order.return_requested_email", order)).isEqualTo(2);
  }

  /**
   * R15: a decline moves the order to DELIVERED again, and that move starts no new window. An order delivered today,
   * asked to return and declined three days later, may still be asked to return on the seventh day after its delivery,
   * and no longer on the eighth, although it was delivered again only three days later.
   */
  @Test
  void aDeclineStartsNoNewWindow() {
    Placed order = returning.deliveredInCash(shopper);
    LocalDate last = returning.delivering.deliveredOnOf(order).plusDays(7);
    AdminReturns later = returnsAt(Clock.offset(clock, Duration.ofDays(3)), 7);
    UserId who = new UserId(admin.id());
    later.ask(who, order.number(), OrderStatus.DELIVERED, ReturnReason.DAMAGED, null, UUID.randomUUID());
    later.decline(who, order.number(), OrderStatus.RETURN_REQUESTED, WHY_NOT, UUID.randomUUID());
    assertThat(dayOf(returning.delivering.enteredAtOf(order, "DELIVERED")))
        .as("delivered again three days later")
        .isAfterOrEqualTo(last.minusDays(4));

    assertThat(returning.adminRead(order).required("returnLastDay").asString()).isEqualTo(last.toString());
    assertThat(windowsAt(justBefore(last.plusDays(1))).stateOf(shown(order)).open()).isTrue();
    assertThat(windowsAt(startOf(last.plusDays(1))).stateOf(shown(order)).open()).isFalse();
    assertThat(
            refusal(
                () ->
                    returnsAt(startOf(last.plusDays(1)), 7)
                        .ask(who, order.number(), OrderStatus.DELIVERED, ReturnReason.FAULTY, null, UUID.randomUUID())))
        .isEqualTo(OrderErrorCode.RETURN_WINDOW_OVER);
    returnsAt(justBefore(last.plusDays(1)), 7)
        .ask(who, order.number(), OrderStatus.DELIVERED, ReturnReason.FAULTY, null, UUID.randomUUID());
    assertThat(returning.factsOf(order).asked()).containsExactly("DAMAGED", "FAULTY");
  }

  /**
   * R12: the shopper's page names the last day of the window while a return may be asked for, and nothing before
   * delivery, while the return waits, or after the window. The shopper's history has each move.
   */
  @Test
  void theShopperSeesTheLastDayAndTheirReturn() {
    Placed shipped = returning.delivering.shippedInCash(shopper);
    assertThat(Cancelling.read(shopper, shipped).required("returnLastDay").isNull()).as("shipped").isTrue();
    Placed order = returning.deliveredInCash(shopper);
    LocalDate delivered = returning.delivering.deliveredOnOf(order);
    JsonNode open = Cancelling.read(shopper, order);
    assertThat(open.required("returnLastDay").asString()).isEqualTo(delivered.plusDays(7).toString());

    assertAsked(returning.ask(order, "WRONG_ITEM", SAID, UUID.randomUUID()), order);

    JsonNode asked = Cancelling.read(shopper, order);
    assertThat(asked.required("status").asString()).isEqualTo("RETURN_REQUESTED");
    assertThat(asked.required("returnLastDay").isNull()).as("while it waits").isTrue();
    JsonNode last = asked.required("history").get(asked.required("history").size() - 1);
    assertThat(last.required("to").asString()).isEqualTo("RETURN_REQUESTED");
    assertThat(asked.toString()).as("the note is for the shop").doesNotContain(SAID);
    Placed over = returning.deliveredInCash(shopper);
    assertThat(windowsAt(Clock.offset(clock, Duration.ofDays(9))).lastDayOpenNow(shown(over)))
        .as("after the window, as the shopper's page reads it then")
        .isNull();
  }

  /** R13: the shopper's copy of their data names why they asked to return, beside an admin's cancel reason. */
  @Test
  void theShoppersCopyNamesTheReasonOfTheReturn() {
    Placed order = returning.deliveredInCash(shopper);
    assertAsked(returning.ask(order, "FAULTY", null, UUID.randomUUID()), order);
    assertDeclined(returning.decline(order, WHY_NOT, UUID.randomUUID()), order);

    SavedOrder saved =
        shop.getBean(OrderDataApi.class).ordersOf(shopper.id()).stream()
            .filter(each -> each.number().equals(order.number()))
            .findFirst()
            .orElseThrow();

    List<SavedOrder.Step> steps = saved.history();
    assertThat(steps.stream().map(SavedOrder.Step::status))
        .containsExactly("CONFIRMED", "PACKED", "SHIPPED", "DELIVERED", "RETURN_REQUESTED", "DELIVERED");
    assertThat(steps.stream().map(SavedOrder.Step::reason))
        .containsExactly(null, null, null, null, "FAULTY", null);
    assertThat(steps.getLast().note()).isEqualTo(WHY_NOT);
  }

  /** R14: an order paid online is asked to return and declined the same, and its money stays as it was. */
  @Test
  void anOrderPaidOnlineIsAskedToReturnAndDeclinedTheSame() {
    Placed order = returning.deliveredAndPaid(shopper);
    Facts before = returning.factsOf(order);

    assertAsked(returning.ask(order, "DAMAGED", null, UUID.randomUUID()), order);
    assertDeclined(returning.decline(order, WHY_NOT, UUID.randomUUID()), order);

    Facts after = returning.factsOf(order);
    assertThat(after.payment()).isEqualTo(before.payment()).isEqualTo("CAPTURED");
    assertThat(after.refunds()).isEqualTo(before.refunds()).isEmpty();
    assertThat(after.creditNotes()).isEmpty();
    assertThat(after.stock()).isEqualTo("CONSUMED");
    assertThat(after.askedEmails()).isOne();
    assertThat(after.declinedEmails()).isOne();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /**
   * The admin's action of returns, as the shop builds it, with its own clock and number of days: the shop at that
   * moment, whose moves are written then too.
   */
  private AdminReturns returnsAt(Clock at, int days) {
    ReturnRequests requests = shop.getBean(ReturnRequests.class);
    PlatformTransactionManager transactions = shop.getBean(PlatformTransactionManager.class);
    return new AdminReturns(
        shop.getBean(OrderBook.class),
        requests,
        shop.getBean(ReturnedLines.class),
        windowsAt(at, days),
        new OrderStates(shop.getBean(StatusHistory.class), shop, at, transactions),
        transactions);
  }

  /** The return windows as the shop reads them at this moment, with its setting of seven days. */
  private ReturnWindows windowsAt(Clock at) {
    return windowsAt(at, 7);
  }

  private ReturnWindows windowsAt(Clock at, int days) {
    return new ReturnWindows(shop.getBean(ReturnRequests.class), new ReturnSettings(days), at);
  }

  /** The order as the pages read it. */
  private ShownOrder shown(Placed order) {
    return shop.getBean(OrderBook.class).shown(order.id()).orElseThrow();
  }

  /** A clock that stands at the first moment of this day in India. */
  private static Clock startOf(LocalDate day) {
    return Clock.fixed(india(day, LocalTime.MIDNIGHT), ZoneOffset.UTC);
  }

  /** A clock that stands at the last moment before this day in India, as the database keeps moments. */
  private static Clock justBefore(LocalDate day) {
    return Clock.fixed(india(day, LocalTime.MIDNIGHT).minusNanos(1_000), ZoneOffset.UTC);
  }

  /** The code of the refusal, or null when it succeeded. */
  private static OrderErrorCode refusal(Runnable call) {
    try {
      call.run();
      return null;
    } catch (ServiceException refused) {
      return (OrderErrorCode) refused.errorCode();
    }
  }

  private static Instant india(LocalDate day, LocalTime time) {
    return LocalDateTime.of(day, time).atZone(ReturnWindow.INDIA).toInstant();
  }

  private UUID deliveryKeyOf(Placed order) {
    return database.queryForObject(
        "SELECT move_key FROM orders.order_status_history WHERE order_id = ? AND to_status = 'DELIVERED'",
        UUID.class,
        order.id().value());
  }

  private String emailOf(Shopper who) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }
}
