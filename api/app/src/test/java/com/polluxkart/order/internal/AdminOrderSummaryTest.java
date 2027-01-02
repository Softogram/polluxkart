package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.JSON;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrdersForAdmins;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * The numbers of the dashboard (#163): what waits to be packed, with its cash, and the orders placed today and in the
 * last seven days by where each stands now, every one of them equal to its list of #147, with India days that turn at
 * 18:30 in UTC, and one query whatever the orders. The ids are those of the test plan,
 * docs/design/test/issue-163-admin-dashboard.md.
 *
 * <p>The periods see every order of the shared test database. So each test places its orders on India days of its
 * own, from 2051 on, and moves a clock of its own there; {@code AdminOrdersTest} takes 2041 on. What waits to be packed
 * has no day, so its tests count what their own orders add.
 */
@IntegrationTest
class AdminOrderSummaryTest {

  private static final String ORDERS = "/api/v1/admin/orders";

  private static final String SUMMARY = ORDERS + "/summary";

  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  /** The days that the tests of this class take, twenty for each, so that no two share a week. */
  private static final AtomicInteger NEXT_DAY = new AtomicInteger();

  /** The schemas that the summary must never ask: identity's is the session's of each request. */
  private static final String[] ANY_OTHER = {
    "catalog", "inventory", "cart", "media", "promotion", "shipping", "audit", "payment"
  };

  /** The totals of OrderWalk's orders: one line of Rs 29,999 each, less Rs 5,000 for the coupon, and Rs 49 for cash. */
  private static final long ONE_LINE = 2_999_900L;

  private static final long COUPON = 500_000L;

  private static final long CASH_FEE = 4_900L;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private OrdersForAdmins ordersForAdmins;
  @Autowired private LatePaymentBook latePayments;
  @Autowired private ShipRequests shipRequests;
  @Autowired private Statements statements;

  private OrderWalk walk;
  private Person admin;

  @BeforeEach
  void walks() {
    walk = new OrderWalk(database, transactions, states);
    admin = people.admin(port);
  }

  /** S1: the answer names exactly the numbers of the design, and no person and no order. */
  @Test
  void theAnswerNamesItsNumbersAndNoPersonOrOrder() {
    Person shopper = people.shopper(port);
    Placed order = walk.placedAt(idOf(shopper), Instant.now(), 1, false, true);
    LocalDate before = LocalDate.now(INDIA);

    JsonNode summary = summary();

    LocalDate after = LocalDate.now(INDIA);
    assertThat(summary.propertyNames())
        .containsExactly("toPack", "packed", "cashToCome", "placedToday", "placedInSevenDays");
    assertThat(summary.required("toPack").propertyNames())
        .containsExactly("orders", "inCash", "cashToCollectPaise");
    assertThat(summary.required("packed").propertyNames()).containsExactly("orders");
    assertThat(summary.required("cashToCome").propertyNames()).containsExactly("orders", "totalPaise");
    for (String period : List.of("placedToday", "placedInSevenDays")) {
      assertThat(summary.required(period).propertyNames())
          .as(period)
          .containsExactly("from", "to", "orders", "totalPaise", "byStatus");
      // The order of this test is in the seven days, also when the day turned since it was placed.
      for (JsonNode one : byStatus(summary.required(period))) {
        assertThat(one.propertyNames()).as(period).containsExactly("status", "orders", "totalPaise");
      }
    }
    assertThat(byStatus(summary.required("placedInSevenDays"))).isNotEmpty();
    // Today is the day in India by the shop's clock, which may have turned while the test asked.
    LocalDate today = LocalDate.parse(summary.required("placedToday").required("from").asString());
    assertThat(today).isIn(before, after);
    assertThat(summary.required("placedToday").required("to").asString()).isEqualTo(today.toString());
    assertThat(summary.required("placedInSevenDays").required("from").asString())
        .isEqualTo(today.minusDays(6).toString());
    assertThat(summary.required("placedInSevenDays").required("to").asString()).isEqualTo(today.toString());
    // Each number of the answer is the shop's own, in its own field: the same as the summary counts on the server,
    // unless the day turned in between. Nothing else places an order meanwhile: the tests run one after another.
    var counted = summaryAt(Instant.now());
    JsonNode toPack = summary.required("toPack");
    assertThat(List.of(
            toPack.required("orders").asLong(),
            toPack.required("inCash").asLong(),
            toPack.required("cashToCollectPaise").asLong()))
        .isEqualTo(List.of(
            counted.toPack().orders(), counted.toPack().inCash(), counted.toPack().cashToCollect().paise()));
    assertThat(summary.required("packed").required("orders").asLong()).isEqualTo(counted.packed().orders());
    assertThat(List.of(
            summary.required("cashToCome").required("orders").asLong(),
            summary.required("cashToCome").required("totalPaise").asLong()))
        .isEqualTo(List.of(counted.cashToCome().orders(), counted.cashToCome().total().paise()));
    if (counted.today().from().equals(today)) {
      assertThat(answered(summary.required("placedToday"))).isEqualTo(withTotal(counted.today()));
      assertThat(answered(summary.required("placedInSevenDays"))).isEqualTo(withTotal(counted.sevenDays()));
    }
    assertThat(JSON.writeValueAsString(summary))
        .as("numbers only: whoever wants an order opens its list")
        .doesNotContain(order.number(), shopper.id().toString(), "Priya", "9876543210", "Lucknow", "Galaxy");
  }

  /** S2 and S3: each period counts exactly its orders, by where each stands now, at the last moment of a day. */
  @Test
  void eachPeriodCountsExactlyItsOrders() {
    LocalDate day = ownDay();
    Week week = week(day);
    var summary = summaryAt(lastMomentOf(day));

    // Today: the first and the last moment of the day, waiting, confirmed twice and cancelled.
    assertThat(summary.today().from()).isEqualTo(day);
    assertThat(summary.today().to()).isEqualTo(day);
    assertThat(summary.today().orders()).isEqualTo(4);
    assertThat(summary.today().total().paise())
        .isEqualTo(week.waiting + week.confirmedInCash + week.withCoupon + week.cancelled);
    assertThat(inWords(summary.today()))
        .containsExactly(
            "PENDING_PAYMENT 1 " + week.waiting,
            "CONFIRMED 2 " + (week.confirmedInCash + week.withCoupon),
            "CANCELLED 1 " + week.cancelled);
    // The last seven days: also the last moment of yesterday, and the first moment of six days ago.
    assertThat(summary.sevenDays().from()).isEqualTo(day.minusDays(6));
    assertThat(summary.sevenDays().to()).isEqualTo(day);
    assertThat(summary.sevenDays().orders()).isEqualTo(6);
    assertThat(summary.sevenDays().total().paise())
        .isEqualTo(
            week.waiting + week.confirmedInCash + week.withCoupon + week.cancelled + week.paidYesterday
                + week.shippedSixDaysAgo);
    assertThat(inWords(summary.sevenDays()))
        .containsExactly(
            "PENDING_PAYMENT 1 " + week.waiting,
            "CONFIRMED 3 " + (week.confirmedInCash + week.withCoupon + week.paidYesterday),
            "SHIPPED 1 " + week.shippedSixDaysAgo,
            "CANCELLED 1 " + week.cancelled);
    assertThat(summary.today().orders())
        .as("the parts make the whole")
        .isEqualTo(summary.today().byStatus().stream().mapToLong(AdminOrderSummary.ByStatus::orders).sum());
  }

  /** S4: every number of a period is that of its list, with the same filters, counted and summed. */
  @Test
  void everyNumberOfAPeriodIsThatOfItsList() {
    LocalDate day = ownDay();
    week(day);
    var summary = summaryAt(lastMomentOf(day));

    for (AdminOrderSummary.Placed period : List.of(summary.today(), summary.sevenDays())) {
      String days = "from=" + period.from() + "&to=" + period.to();
      assertThat(listed(days)).as(days).isEqualTo(new Listed(period.orders(), period.total().paise()));
      for (AdminOrderSummary.ByStatus one : period.byStatus()) {
        String query = days + "&status=" + one.status();
        assertThat(listed(query)).as(query).isEqualTo(new Listed(one.orders(), one.total().paise()));
      }
    }
  }

  /** S5: the day turns at midnight in India, 18:30 in UTC, and takes its orders along. */
  @Test
  void theDayTurnsAtMidnightInIndia() {
    LocalDate day = ownDay();
    Week week = week(day);
    Instant midnight = day.plusDays(1).atStartOfDay(INDIA).toInstant();
    assertThat(midnight.toString()).endsWith("T18:30:00Z");

    var lastOfToday = summaryAt(midnight.minusMillis(1));
    var firstOfTomorrow = summaryAt(midnight);

    assertThat(lastOfToday.today().from()).isEqualTo(day);
    assertThat(firstOfTomorrow.today().from()).isEqualTo(day.plusDays(1));
    assertThat(firstOfTomorrow.today().orders()).as("the order of the first moment of tomorrow").isEqualTo(1);
    assertThat(inWords(firstOfTomorrow.today())).containsExactly("CONFIRMED 1 " + week.tomorrow);
    // Six days ago leaves the seven days, and tomorrow joins them.
    assertThat(firstOfTomorrow.sevenDays().from()).isEqualTo(day.minusDays(5));
    assertThat(firstOfTomorrow.sevenDays().orders()).isEqualTo(6);
    assertThat(inWords(firstOfTomorrow.sevenDays()))
        .containsExactly(
            "PENDING_PAYMENT 1 " + week.waiting,
            "CONFIRMED 4 " + (week.confirmedInCash + week.withCoupon + week.paidYesterday + week.tomorrow),
            "CANCELLED 1 " + week.cancelled);
  }

  /** S6: a period without orders has no status, and its sum is nothing, not a guess. */
  @Test
  void aPeriodWithoutOrders() {
    LocalDate day = ownDay();
    // An order a moment before the seven days and one a moment after them: neither is in a period. Both are
    // confirmed, in cash, so the query reads them for what waits to be packed.
    walk.placedAt(shopper(), day.minusDays(6).atStartOfDay(INDIA).toInstant().minusMillis(1), 1, false, true);
    walk.placedAt(shopper(), day.plusDays(1).atStartOfDay(INDIA).toInstant(), 1, false, true);

    var summary = summaryAt(day.atTime(LocalTime.NOON).atZone(INDIA).toInstant());

    for (AdminOrderSummary.Placed period : List.of(summary.today(), summary.sevenDays())) {
      assertThat(period.orders()).isZero();
      assertThat(period.total().paise()).isZero();
      assertThat(period.byStatus()).isEmpty();
    }
  }

  /**
   * S7: what waits to be packed is every confirmed order of any day, paid online or in cash, and its cash what the
   * confirmed orders in cash cost. Waiting, packed and cancelled orders are not in it.
   */
  @Test
  void toPackCountsEveryConfirmedOrderWithItsCash() {
    LocalDate day = ownDay();
    UserId shopper = idOf(people.shopper(port));
    Instant noon = day.atTime(LocalTime.NOON).atZone(INDIA).toInstant();
    var before = summaryAt(noon).toPack();

    walk.placedAt(shopper, noon, 2, false, true);
    walk.placedAt(idOf(people.shopper(port)), noon.plusSeconds(1), 1, true, true);
    walk.walked(walk.placedAt(shopper, noon.plusSeconds(2), 3, false, false), OrderStatus.CONFIRMED, false, idOf(admin));
    walk.placedAt(shopper, noon.plusSeconds(3), 1, false, false);
    Person other = people.shopper(port);
    walk.walked(walk.placedAt(idOf(other), noon.plusSeconds(4), 1, false, true), OrderStatus.PACKED, true, idOf(admin));
    walk.walked(
        walk.placedAt(idOf(people.shopper(port)), noon.plusSeconds(5), 1, false, true),
        OrderStatus.CANCELLED,
        true,
        idOf(admin));
    var after = summaryAt(noon).toPack();

    assertThat(after.orders() - before.orders()).isEqualTo(3);
    assertThat(after.inCash() - before.inCash()).isEqualTo(2);
    assertThat(after.cashToCollect().paise() - before.cashToCollect().paise())
        .isEqualTo(2 * ONE_LINE + CASH_FEE + ONE_LINE - COUPON + CASH_FEE);
    // And the lists that the dashboard links to say the same, whatever the other tests left.
    assertThat(listed("status=CONFIRMED").orders()).isEqualTo(after.orders());
    assertThat(listed("status=CONFIRMED&paymentStatus=COD_PENDING"))
        .isEqualTo(new Listed(after.inCash(), after.cashToCollect().paise()));
  }

  /**
   * S10 (#424): what waits for the courier is every packed order of any day, and the cash to come every delivered
   * order in cash whose cash nobody recorded, with what it is worth. Confirmed, shipped, cancelled, delivered with its
   * cash recorded and orders paid online are in neither, and each number is that of the list that the start page leads
   * to.
   */
  @Test
  void packedAndCashToComeCountExactlyTheirOrders() {
    LocalDate day = ownDay();
    Instant noon = day.atTime(LocalTime.NOON).atZone(INDIA).toInstant();
    // Long before the seven days, so that only these two numbers read the orders placed then.
    Instant longBefore = day.minusDays(30).atTime(LocalTime.NOON).atZone(INDIA).toInstant();
    var before = summaryAt(noon);

    // Packed three times: in cash, one of them placed long before, and once paid online. Three, and two below, so
    // that neither number can stand for the other.
    walk.walked(walk.placedAt(shopper(), longBefore, 1, false, true), OrderStatus.PACKED, true, idOf(admin));
    walk.walked(walk.placedAt(shopper(), noon.plusSeconds(1), 2, false, false), OrderStatus.PACKED, false, idOf(admin));
    walk.walked(walk.placedAt(shopper(), noon.plusSeconds(8), 1, false, true), OrderStatus.PACKED, true, idOf(admin));
    // Delivered in cash twice, one placed long before and one with a coupon, and once paid online.
    walk.walked(
        walk.placedAt(shopper(), longBefore.plusSeconds(2), 2, false, true), OrderStatus.DELIVERED, true, idOf(admin));
    walk.walked(walk.placedAt(shopper(), noon.plusSeconds(3), 1, true, true), OrderStatus.DELIVERED, true, idOf(admin));
    walk.walked(
        walk.placedAt(shopper(), noon.plusSeconds(4), 1, false, false), OrderStatus.DELIVERED, false, idOf(admin));
    // In neither: confirmed, shipped in cash, cancelled, and delivered in cash with its cash recorded. The cancelled
    // one comes after the delivered ones in the lifecycle, so that the query's rows go on after theirs.
    walk.placedAt(shopper(), noon.plusSeconds(5), 1, false, true);
    walk.walked(walk.placedAt(shopper(), noon.plusSeconds(9), 1, false, true), OrderStatus.CANCELLED, true, idOf(admin));
    walk.walked(walk.placedAt(shopper(), noon.plusSeconds(6), 1, false, true), OrderStatus.SHIPPED, true, idOf(admin));
    Placed collected =
        walk.walked(
            walk.placedAt(shopper(), noon.plusSeconds(7), 1, false, true), OrderStatus.DELIVERED, true, idOf(admin));
    database.update(
        """
        INSERT INTO orders.cash_collections (order_id, collection_key, collected_by, collected_at)
        VALUES (?, ?, ?, now())
        """,
        collected.id().value(),
        UUID.randomUUID(),
        idOf(admin).value());
    database.update(
        "UPDATE orders.orders SET payment_status = 'COD_COLLECTED' WHERE id = ?", collected.id().value());
    var after = summaryAt(noon);

    assertThat(after.packed().orders() - before.packed().orders()).isEqualTo(3);
    assertThat(after.cashToCome().orders() - before.cashToCome().orders()).isEqualTo(2);
    assertThat(after.cashToCome().total().paise() - before.cashToCome().total().paise())
        .isEqualTo(2 * ONE_LINE + CASH_FEE + ONE_LINE - COUPON + CASH_FEE);
    assertThat(listed("status=PACKED").orders()).isEqualTo(after.packed().orders());
    assertThat(listed("status=DELIVERED&paymentStatus=COD_PENDING"))
        .isEqualTo(new Listed(after.cashToCome().orders(), after.cashToCome().total().paise()));
  }

  /** S8: one query in the order service's schema, however many orders there are, and none in another. */
  @Test
  void oneQueryWhateverTheOrders() {
    assertThat(statements.causedBy(this::summary, "orders")).isEqualTo(1);
    for (int i = 0; i < 30; i++) {
      walk.placedAt(shopper(), Instant.now(), 1 + i % 3, i % 2 == 0, i % 4 == 0);
    }
    // And what the start page counts since #424: packed, and delivered with its cash to come.
    walk.walked(walk.placedAt(shopper(), Instant.now(), 1, false, true), OrderStatus.PACKED, true, idOf(admin));
    walk.walked(walk.placedAt(shopper(), Instant.now(), 1, false, true), OrderStatus.DELIVERED, true, idOf(admin));

    assertThat(statements.causedBy(this::summary, "orders")).isEqualTo(1);
    assertThat(statements.causedBy(this::summary, ANY_OTHER)).isZero();
  }

  /** S9: only an admin may ask, and a shopper reads nothing of it. */
  @Test
  void onlyAnAdminMayAsk() {
    Answer asAShopper = people.shopper(port).browser().get(SUMMARY);
    assertThat(asAShopper.status()).isEqualTo(403);
    assertThat(asAShopper.body()).doesNotContain("toPack", "placedToday");

    Answer asAStranger = new Browser(port).get(SUMMARY);
    assertThat(asAStranger.status()).isEqualTo(401);
  }

  /**
   * The orders of one week of a test, ending on its day, of other shoppers each, with totals that all differ, so that
   * a sum of the wrong orders shows.
   */
  private Week week(LocalDate day) {
    Instant start = day.atStartOfDay(INDIA).toInstant();
    Instant end = day.plusDays(1).atStartOfDay(INDIA).toInstant();
    Week week = new Week();
    // The first moment of the day: online, waiting for its payment.
    walk.placedAt(shopper(), start, 1, false, false);
    week.waiting = ONE_LINE;
    walk.placedAt(shopper(), day.atTime(LocalTime.NOON).atZone(INDIA).toInstant(), 2, false, true);
    week.confirmedInCash = 2 * ONE_LINE + CASH_FEE;
    // The last moment of the day.
    walk.placedAt(shopper(), end.minusMillis(1), 1, true, true);
    week.withCoupon = ONE_LINE - COUPON + CASH_FEE;
    walk.walked(
        walk.placedAt(shopper(), start.plusSeconds(36_000), 1, true, false), OrderStatus.CANCELLED, false, idOf(admin));
    week.cancelled = ONE_LINE - COUPON;
    // The last moment of yesterday, paid online since.
    walk.walked(
        walk.placedAt(shopper(), start.minusMillis(1), 3, false, false), OrderStatus.CONFIRMED, false, idOf(admin));
    week.paidYesterday = 3 * ONE_LINE;
    // The first moment of six days ago, shipped since.
    Instant sixDaysAgo = day.minusDays(6).atStartOfDay(INDIA).toInstant();
    walk.walked(walk.placedAt(shopper(), sixDaysAgo, 1, false, true), OrderStatus.SHIPPED, true, idOf(admin));
    week.shippedSixDaysAgo = ONE_LINE + CASH_FEE;
    // The last moment of seven days ago, and the first of tomorrow: in neither period. Both are confirmed, in cash,
    // so the query reads them for what waits to be packed, and only the edges of each period leave them out.
    walk.placedAt(shopper(), sixDaysAgo.minusMillis(1), 2, true, true);
    walk.placedAt(shopper(), end, 2, false, true);
    week.tomorrow = 2 * ONE_LINE + CASH_FEE;
    return week;
  }

  /** The totals of a week's orders, by what each is. */
  private static final class Week {
    long waiting;
    long confirmedInCash;
    long withCoupon;
    long cancelled;
    long paidYesterday;
    long shippedSixDaysAgo;
    long tomorrow;
  }

  /** The summary as the shop's clock would give it at this moment. It needs nothing of payment. */
  private AdminOrderSummary summaryAt(Instant now) {
    PaymentDataApi neverAsked =
        new PaymentDataApi() {
          @Override
          public List<SavedPayment> paymentsOf(List<OrderId> orders) {
            throw new AssertionError("the summary asks payment");
          }

          @Override
          public List<SavedPaymentMessage> messagesOf(List<OrderId> orders) {
            throw new AssertionError("the summary asks payment");
          }

          @Override
          public List<SavedRefund> refundsOf(List<OrderId> orders) {
            throw new AssertionError("the summary asks payment");
          }
        };
    PaymentApi neverTaken =
        (PaymentApi)
            Proxy.newProxyInstance(
                PaymentApi.class.getClassLoader(),
                new Class<?>[] {PaymentApi.class},
                (self, method, arguments) -> {
                  throw new AssertionError("the summary asks payment");
                });
    ShippingApi noParcels =
        (ShippingApi)
            Proxy.newProxyInstance(
                ShippingApi.class.getClassLoader(),
                new Class<?>[] {ShippingApi.class},
                (self, method, arguments) -> {
                  throw new AssertionError("the summary asks shipping");
                });
    return new AdminOrders(
            ordersForAdmins,
            neverAsked,
            neverTaken,
            latePayments,
            null,
            shipRequests,
            null,
            noParcels,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            Clock.fixed(now, ZoneOffset.UTC))
        .summary();
  }

  /** A period of the answer as its count and value, then each of its rows. */
  private static List<String> answered(JsonNode period) {
    List<String> words = new ArrayList<>();
    words.add(period.required("orders").asLong() + " " + period.required("totalPaise").asLong());
    for (JsonNode one : byStatus(period)) {
      words.add(
          one.required("status").asString() + " " + one.required("orders").asLong() + " "
              + one.required("totalPaise").asLong());
    }
    return words;
  }

  /** A period of the summary in the words of {@link #answered}. */
  private static List<String> withTotal(AdminOrderSummary.Placed period) {
    List<String> words = new ArrayList<>();
    words.add(period.orders() + " " + period.total().paise());
    words.addAll(inWords(period));
    return words;
  }

  private static List<String> inWords(AdminOrderSummary.Placed period) {
    return period.byStatus().stream().map(one -> one.status() + " " + one.orders() + " " + one.total().paise()).toList();
  }

  /** How many orders a list holds, and what they cost together, from all of its pages. */
  private record Listed(long orders, long totalPaise) {}

  private Listed listed(String query) {
    long total = 0;
    long orders = -1;
    long seen = 0;
    // At most a thousand pages, so that a list that never ends fails instead of running for ever.
    for (int page = 1; page <= 1_000; page++) {
      JsonNode list = list(query + "&size=100&page=" + page);
      orders = list.required("totalItems").asLong();
      for (JsonNode item : list.required("items")) {
        total += item.required("totalPaise").asLong();
        seen++;
      }
      if (page >= list.required("totalPages").asInt()) {
        assertThat(seen).as("every order of %s was read", query).isEqualTo(orders);
        return new Listed(orders, total);
      }
    }
    throw new AssertionError("the list " + query + " has more than a thousand pages");
  }

  private JsonNode list(String query) {
    Answer answer = admin.browser().get(ORDERS + "?" + query);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private JsonNode summary() {
    Answer answer = admin.browser().get(SUMMARY);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<JsonNode> byStatus(JsonNode period) {
    List<JsonNode> found = new ArrayList<>();
    period.required("byStatus").forEach(found::add);
    return found;
  }

  private UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  /** A day of India that no other test takes, with the nineteen around it. */
  private static LocalDate ownDay() {
    return LocalDate.of(2051, 1, 10).plusDays(20L * NEXT_DAY.getAndIncrement());
  }

  private static Instant lastMomentOf(LocalDate day) {
    return day.plusDays(1).atStartOfDay(INDIA).toInstant().minusMillis(1);
  }

  private static UserId idOf(Person person) {
    return new UserId(person.id());
  }
}
