package com.polluxkart.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.api.DeliveredLinesApi;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.internal.Receiving;
import com.polluxkart.review.api.LeavingReviewersApi;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reviews from shoppers who received the product (#160), asked for as the website asks, with orders delivered by the
 * admin's addresses. A test that needs a published review publishes it by hand, as #161's admin will. The ids are
 * those of docs/design/test/issue-160-verified-reviews.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReviewsTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String REVIEWS = "/api/v1/reviews";
  private static final String MINE = "/api/v1/reviews/mine/";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private DeliveredLinesApi deliveredLines;
  @Autowired private LeavingReviewersApi leaving;

  private Receiving receiving;

  @BeforeEach
  void aPhoneACourierAndAnAdmin() {
    noReviews();
    receiving = new Receiving(shop, people, port);
  }

  @AfterEach
  void asANewShopHasIt() {
    receiving.tidyUp();
    noReviews();
  }

  /** Other tests write reviews too. Their reviews go with their purchases. */
  private void noReviews() {
    database.update("DELETE FROM review.purchases");
  }

  // Who may review

  /** R1, M1, P1, P5: the delivery is noted, and the review waits and is shown to nobody else. */
  @Test
  void aShopperWhoReceivedItWritesAReviewThatWaits(CapturedOutput output) {
    Person priya = receiving.shopper();
    OrderId order = receiving.delivered(priya);
    String product = productOf(order);
    awaitPurchases(order, 1);
    Map<String, Object> purchase =
        database.queryForMap("SELECT * FROM review.purchases WHERE order_id = ?", order.value());
    assertThat(purchase)
        .containsEntry("user_id", priya.id())
        .containsEntry("product_id", UUID.fromString(product))
        .containsEntry("sku_id", UUID.fromString(skuOf(order)))
        .containsEntry("version", choicesOf(order))
        .containsEntry("delivered_at", deliveredAtOf(order));
    JsonNode before = json(priya.browser().get(MINE + product), 200);
    assertThat(before.required("reviewer").asBoolean()).isTrue();
    assertThat(before.required("received").asBoolean()).isTrue();
    assertThat(before.required("review").isNull()).isTrue();

    Answer written = priya.browser().post(MINE + product, form(4, "Good phone", "Bright screen.\n\nLasts a day."));

    JsonNode own = json(written, 201);
    assertThat(own.required("rating").asInt()).isEqualTo(4);
    assertThat(own.required("title").asString()).isEqualTo("Good phone");
    assertThat(own.required("text").asString()).isEqualTo("Bright screen.\n\nLasts a day.");
    assertThat(own.required("shownAs").asString()).isEqualTo("Priya");
    assertThat(own.required("version").asString()).isEqualTo(choicesOf(order));
    assertThat(own.required("status").asString()).isEqualTo("PENDING");
    assertThat(own.required("publishedAt").isNull()).isTrue();
    assertThat(json(priya.browser().get(MINE + product), 200).required("review")).isEqualTo(own);
    JsonNode page = json(new Browser(port).get(REVIEWS + "?product=" + product), 200);
    assertThat(page.required("summary").isNull()).as("nothing is counted").isTrue();
    assertThat(page.required("items")).as("nothing is shown").isEmpty();
    assertThat(page.required("nextCursor").isNull()).isTrue();
    assertThat(pageNewsOf(product)).as("a review that waits changes no page").isZero();
    assertThat(Logs.withEvent(output, "review_written"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("productId").asString()).isEqualTo(product));
    Logs.assertNeverMention(output, "Good phone", "Bright screen", "Lasts a day");
  }

  /** R2: the same delivery told twice more is written once, and an order that is only shipped teaches nothing. */
  @Test
  void theSameDeliveryToldAgainIsWrittenOnceAndAShippedOrderTeachesNothing() {
    Person priya = receiving.shopper();
    OrderId order = receiving.delivered(priya);
    awaitPurchases(order, 1);
    String before = database.queryForObject("SELECT p::text FROM review.purchases p WHERE order_id = ?", String.class,
        order.value());
    OrderId shipped = receiving.shipped(priya);

    var transaction = new TransactionTemplate(transactions);
    for (OrderId told : List.of(order, order, shipped)) {
      transaction.executeWithoutResult(
          status -> events.publishEvent(new OrderDelivered(told, "PK-TOLD", new UserId(priya.id()), Instant.now())));
    }
    awaitListener("review.note_delivery");

    assertThat(database.queryForObject("SELECT p::text FROM review.purchases p WHERE order_id = ?", String.class,
        order.value())).isEqualTo(before);
    assertThat(purchasesOf(shipped)).isZero();
    assertThat(database.queryForObject("SELECT count(*) FROM review.purchases WHERE user_id = ?", Integer.class,
        priya.id())).isOne();
    assertThat(
            database.queryForList(
                """
                SELECT status FROM platform.event_publication
                 WHERE listener_id = 'review.note_delivery' AND (serialized_event LIKE ? OR serialized_event LIKE ?)
                """,
                String.class,
                "%" + order.value() + "%",
                "%" + shipped.value() + "%"))
        .as("each delivery told again ends well, and none waits for a second try")
        .hasSize(4)
        .containsOnly("COMPLETED");
  }

  /** R3: a shopper who never ordered it, whose order is only shipped, or who names no product. */
  @Test
  void whoReceivedNothingIsRefused() {
    Person priya = receiving.shopper();
    Person rahul = receiving.shopper();
    OrderId shipped = receiving.shipped(rahul);
    String product = productOf(shipped);

    for (Answer refused :
        List.of(
            priya.browser().post(MINE + product, form(5, "Great", "Great.")),
            rahul.browser().post(MINE + product, form(5, "Great", "Great.")),
            rahul.browser().post(MINE + UUID.randomUUID(), form(5, "Great", "Great.")))) {
      assertThat(refused.status()).as(refused.body()).isEqualTo(409);
      assertThat(refused.code()).isEqualTo("not_received");
    }
    assertThat(json(priya.browser().get(MINE + product), 200).required("received").asBoolean()).isFalse();
    assertThat(reviews()).isZero();
  }

  /** R4, R5: one review of a product each, also after a second order of it, and also when both come at once. */
  @Test
  void eachShopperWritesOneReviewOfAProduct() throws Exception {
    Person priya = receiving.shopper();
    OrderId first = receiving.delivered(priya);
    OrderId second = receiving.delivered(priya);
    String product = productOf(first);
    awaitPurchases(second, 1);
    assertThat(priya.browser().post(MINE + product, form(4, "Good", "Good.")).status()).isEqualTo(201);

    Answer again = priya.browser().post(MINE + product, form(1, "Bad", "Bad."));

    assertThat(again.status()).as(again.body()).isEqualTo(409);
    assertThat(again.code()).isEqualTo("already_reviewed");
    assertThat(database.queryForObject("SELECT order_id FROM review.reviews WHERE user_id = ?", UUID.class,
        priya.id())).as("it points at the newest delivery").isEqualTo(second.value());

    Person rahul = receiving.shopper();
    awaitPurchases(receiving.delivered(rahul), 1);
    List<Answer> atOnce =
        Browser.atOnce(
            () -> rahul.browser().post(MINE + product, form(5, "One", "One.")),
            () -> rahul.browser().post(MINE + product, form(3, "Two", "Two.")));

    assertThat(atOnce).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
    assertThat(atOnce).filteredOn(answer -> answer.status() == 409).singleElement()
        .extracting(Answer::code).isEqualTo("already_reviewed");
    assertThat(reviews()).isEqualTo(2);
  }

  /** R6: nobody writes without signing in, and an admin writes none, also of what they received. */
  @Test
  void strangersAndAdminsWriteNothing() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    Person admin = receiving.admin();
    database.update(
        """
        INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
        VALUES (gen_random_uuid(), gen_random_uuid(), ?, ?::uuid, '', now())
        """,
        admin.id(),
        product);

    Answer stranger = new Browser(port).post(MINE + product, form(5, "Great", "Great."));
    Answer byTheShop = admin.browser().post(MINE + product, form(5, "Great", "Great."));

    assertThat(stranger.status()).isEqualTo(401);
    assertThat(stranger.code()).isEqualTo("unauthenticated");
    assertThat(byTheShop.status()).isEqualTo(403);
    assertThat(byTheShop.code()).isEqualTo("forbidden");
    assertThat(admin.browser().put(MINE + product, form(5, "Great", "Great.")).code()).isEqualTo("forbidden");
    assertThat(admin.browser().delete(MINE + product).code()).isEqualTo("forbidden");
    // Reading only says that the shop's accounts write none, also of what they received.
    JsonNode read = json(admin.browser().get(MINE + product), 200);
    assertThat(read.required("reviewer").asBoolean()).isFalse();
    assertThat(read.required("received").asBoolean()).isFalse();
    assertThat(read.required("review").isNull()).isTrue();
    assertThat(reviews()).isZero();
  }

  /** R7: each rule of the form names its field, and what is tidied is what is kept. */
  @Test
  void aFormThatBreaksARuleNamesEachField() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    awaitAnyPurchaseOf(priya);
    Map<String, Object> wrong = new HashMap<>();
    wrong.put("rating", 6);
    wrong.put("title", " \t ");
    wrong.put("text", "a".repeat(2001));

    Answer refused = priya.browser().post(MINE + product, wrong);

    assertThat(refused.status()).as(refused.body()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("validation_failed");
    assertThat(fieldsOf(refused))
        .containsOnly(
            Map.entry("rating", "out_of_range"),
            Map.entry("title", "required"),
            Map.entry("text", "invalid_length"),
            Map.entry("shownAs", "required"));
    wrong.put("rating", 0);
    assertThat(fieldsOf(priya.browser().post(MINE + product, wrong))).containsEntry("rating", "out_of_range");
    assertThat(reviews()).isZero();

    Map<String, Object> untidy = new HashMap<>(form(5, "  Very\ngood  ", "  First line.\r\n\r\n\r\n\r\nSecond\t\tline.  "));
    untidy.put("shownAs", "  Priya\u0007 S  ");
    JsonNode kept = json(priya.browser().post(MINE + product, untidy), 201);

    assertThat(kept.required("title").asString()).isEqualTo("Very good");
    assertThat(kept.required("text").asString()).isEqualTo("First line.\n\nSecond line.");
    assertThat(kept.required("shownAs").asString()).isEqualTo("Priya S");
  }

  /** R8: an order that was returned since is still one that reached its shopper; one on its way is not. */
  @Test
  void aReturnedOrderStillCountsAsReceived() {
    Person priya = receiving.shopper();

    assertThat(deliveredLines.linesOf(receiving.walkedTo("RETURNED", priya))).hasSize(1);
    assertThat(deliveredLines.linesOf(receiving.walkedTo("SHIPPED", priya))).isEmpty();
    assertThat(deliveredLines.linesOf(new OrderId(UUID.randomUUID()))).isEmpty();
  }

  /** R9: the database itself refuses a review without a delivery of the product to its writer. */
  @Test
  void theDatabaseRefusesAReviewWithoutAPurchase() {
    Person priya = receiving.shopper();
    OrderId order = receiving.delivered(priya);
    String product = productOf(order);
    awaitPurchases(order, 1);

    // The purchase is Priya's, and a review of it by somebody else points at nothing.
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as,
                                                written_at, changed_at)
                    VALUES (gen_random_uuid(), ?::uuid, ?, ?::uuid, 5, 'Planted', 'Planted.', 'Someone', now(), now())
                    """,
                    product,
                    order.value(),
                    skuOf(order)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("reviews_purchase_fk");
  }

  // One's own review

  /** M2, P4: a change of a published review takes it back to waiting and off the page; the same words change nothing. */
  @Test
  void aChangeWaitsForAnAdminAgain() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    awaitAnyPurchaseOf(priya);
    json(priya.browser().post(MINE + product, form(5, "Great", "Great.")), 201);
    publish(priya, Instant.now());
    assertThat(json(new Browser(port).get(REVIEWS + "?product=" + product), 200).required("items")).hasSize(1);

    JsonNode changed = json(priya.browser().put(MINE + product, form(2, "Broke", "It broke after a week.")), 200);

    assertThat(changed.required("status").asString()).isEqualTo("PENDING");
    assertThat(changed.required("publishedAt").isNull()).isTrue();
    assertThat(changed.required("rating").asInt()).isEqualTo(2);
    JsonNode page = json(new Browser(port).get(REVIEWS + "?product=" + product), 200);
    assertThat(page.required("summary").isNull()).isTrue();
    assertThat(page.required("items")).isEmpty();
    assertThat(pageNewsOf(product)).isOne();

    JsonNode same = json(priya.browser().put(MINE + product, form(2, "Broke", "It broke after a week.")), 200);

    assertThat(same).as("nothing changed").isEqualTo(changed);
    assertThat(pageNewsOf(product)).isOne();
  }

  /** M3, M4, P4: no review to change; a delete, twice, and the page of a published one hears it. */
  @Test
  void aShopperDeletesTheirReview() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    awaitAnyPurchaseOf(priya);
    Answer nothing = priya.browser().put(MINE + product, form(5, "Great", "Great."));
    assertThat(nothing.status()).isEqualTo(404);
    assertThat(nothing.code()).isEqualTo("review_not_found");
    json(priya.browser().post(MINE + product, form(5, "Great", "Great.")), 201);
    publish(priya, Instant.now());
    // Making the product told the website its tag already, so only one more counts.
    int told = websiteNewsOf(product);

    assertThat(priya.browser().delete(MINE + product).status()).isEqualTo(204);
    assertThat(priya.browser().delete(MINE + product).status()).isEqualTo(204);

    assertThat(reviews()).isZero();
    assertThat(json(priya.browser().get(MINE + product), 200).required("review").isNull()).isTrue();
    assertThat(pageNewsOf(product)).isOne();
    awaitListener("catalog.product_page_outdated");
    assertThat(websiteNewsOf(product))
        .as("catalog tells the website the tag of the product's page, once")
        .isEqualTo(told + 1);
    assertThat(json(priya.browser().post(MINE + product, form(3, "Again", "Again.")), 201)).isNotNull();
  }

  /** M5: another shopper reaches nothing of a review by naming its product. */
  @Test
  void nobodyReachesAnothersReview() {
    Person priya = receiving.shopper();
    Person rahul = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    awaitAnyPurchaseOf(priya);
    json(priya.browser().post(MINE + product, form(5, "Mine", "Mine.")), 201);
    String before = database.queryForObject("SELECT r::text FROM review.reviews r WHERE user_id = ?", String.class,
        priya.id());

    Answer changed = rahul.browser().put(MINE + product, form(1, "Changed", "Changed."));
    Answer deleted = rahul.browser().delete(MINE + product);
    JsonNode read = json(rahul.browser().get(MINE + product), 200);

    assertThat(changed.status()).isEqualTo(404);
    assertThat(changed.code()).isEqualTo("review_not_found");
    assertThat(deleted.status()).isEqualTo(204);
    assertThat(read.required("received").asBoolean()).isFalse();
    assertThat(read.required("review").isNull()).isTrue();
    assertThat(database.queryForObject("SELECT r::text FROM review.reviews r WHERE user_id = ?", String.class,
        priya.id())).isEqualTo(before);
  }

  // What everybody sees

  /** P1, P2: only published reviews, the newest first, summed, and never naming an account or an order. */
  @Test
  void everybodySeesPublishedReviewsAndTheirSummary() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    Instant now = Instant.parse("2026-12-27T10:00:00Z");
    planted(product, 5, "Asha", "PUBLISHED", now.minusSeconds(300));
    UUID newest = planted(product, 4, "Vikram", "PUBLISHED", now);
    planted(product, 4, "Meera", "PUBLISHED", now.minusSeconds(60));
    planted(product, 1, "Waiting", "PENDING", null);
    planted(product, 1, "Rejected", "REJECTED", null);

    JsonNode page = json(new Browser(port).get(REVIEWS + "?product=" + product), 200);

    JsonNode summary = page.required("summary");
    assertThat(summary.required("count").asInt()).isEqualTo(3);
    assertThat(summary.required("averageTenths").asInt()).as("13 stars of 3 is 4.33").isEqualTo(43);
    assertThat(texts(summary.required("perStar"))).containsExactly("0", "0", "0", "2", "1");
    assertThat(texts(page.required("items"), "shownAs")).containsExactly("Vikram", "Meera", "Asha");
    JsonNode first = page.required("items").get(0);
    assertThat(first.propertyNames())
        .containsExactlyInAnyOrder("id", "rating", "title", "text", "shownAs", "version", "publishedAt");
    assertThat(first.required("id").asString()).isEqualTo(newest.toString());
    assertThat(first.required("version").asString()).isEqualTo("Blue, 128 GB");
    assertThat(Instant.parse(first.required("publishedAt").asString())).isEqualTo(now);
    assertThat(page.toString()).doesNotContain(priya.id().toString(), "Waiting", "Rejected");
    assertThat(json(new Browser(port).get(REVIEWS + "?product=" + UUID.randomUUID()), 200).required("summary").isNull())
        .as("an id that is no product has no reviews, as any other")
        .isTrue();
  }

  /** P3: 23 published reviews come in pages of 10, 10 and 3, each once; a cursor that is not ours is refused. */
  @Test
  void manyReviewsComeInPages() {
    Person priya = receiving.shopper();
    String product = productOf(receiving.delivered(priya));
    Instant at = Instant.parse("2026-12-01T10:00:00.123456Z");
    for (int review = 0; review < 23; review++) {
      // Two at each moment, so the cursor needs the id too.
      planted(product, 1 + review % 5, "Reader " + review, "PUBLISHED", at.plusSeconds(review / 2));
    }

    var seen = new ArrayList<String>();
    var sizes = new ArrayList<Integer>();
    String cursor = null;
    do {
      JsonNode page =
          json(
              new Browser(port).get(REVIEWS + "?product=" + product + (cursor == null ? "" : "&cursor=" + cursor)),
              200);
      sizes.add(page.required("items").size());
      seen.addAll(texts(page.required("items"), "id"));
      assertThat(page.required("summary").required("count").asInt()).isEqualTo(23);
      cursor = page.required("nextCursor").isNull() ? null : page.required("nextCursor").asString();
    } while (cursor != null);

    assertThat(sizes).containsExactly(10, 10, 3);
    assertThat(new HashSet<>(seen)).hasSize(23);
    for (String wrong : List.of("1_2", "abc", "99999999999999999_" + UUID.randomUUID())) {
      Answer refused = new Browser(port).get(REVIEWS + "?product=" + product + "&cursor=" + wrong);
      assertThat(refused.status()).as(wrong).isEqualTo(400);
      assertThat(refused.code()).isEqualTo("validation_failed");
    }
  }

  // A deleted account

  /** D2, D3: a deletion takes reviews along, a second changes nothing, and a review at the same moment cannot stay. */
  @Test
  void aDeletedAccountTakesItsReviewsAlongAlsoInTheSameMoment() throws Exception {
    Person priya = receiving.shopper();
    Person rahul = receiving.shopper();
    OrderId hers = receiving.delivered(priya);
    String product = productOf(hers);
    awaitPurchases(hers, 1);
    awaitPurchases(receiving.delivered(rahul), 1);
    json(rahul.browser().post(MINE + product, form(5, "His", "His.")), 201);
    String his = database.queryForObject("SELECT r::text FROM review.reviews r WHERE user_id = ?", String.class,
        rahul.id());

    // The review is being saved while the account is deleted: the deletion waits for it, and takes it along.
    var saving = new CountDownLatch(1);
    var mayEnd = new CountDownLatch(1);
    CompletableFuture<Void> writer =
        CompletableFuture.runAsync(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        status -> {
                          database.update(
                              """
                              INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body,
                                                          shown_as, written_at, changed_at)
                              SELECT user_id, product_id, order_id, sku_id, 3, 'Hers', 'Hers.', 'Priya', now(), now()
                                FROM review.purchases WHERE order_id = ?
                              """,
                              hers.value());
                          saving.countDown();
                          waitFor(mayEnd);
                        }));
    waitFor(saving);
    CompletableFuture<Void> deletion = CompletableFuture.runAsync(() -> leaving.forget(new UserId(priya.id())));
    await().atMost(Duration.ofSeconds(10)).until(() -> waitingForALock() > 0);
    mayEnd.countDown();
    writer.get(10, TimeUnit.SECONDS);
    deletion.get(10, TimeUnit.SECONDS);

    assertThat(rowsOf(priya)).isZero();

    // One that comes after finds no purchase.
    Answer later = priya.browser().post(MINE + product, form(3, "Hers", "Hers."));
    assertThat(later.status()).isEqualTo(409);
    assertThat(later.code()).isEqualTo("not_received");

    leaving.forget(new UserId(priya.id()));
    assertThat(rowsOf(priya)).isZero();
    assertThat(database.queryForObject("SELECT r::text FROM review.reviews r WHERE user_id = ?", String.class,
        rahul.id())).as("his stays").isEqualTo(his);
  }

  // Helpers.

  private static Map<String, Object> form(int rating, String title, String text) {
    return Map.of("rating", rating, "title", title, "text", text, "shownAs", "Priya");
  }

  private static JsonNode json(Answer answer, int status) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    return JSON.readTree(answer.body());
  }

  private static Map<String, String> fieldsOf(Answer answer) {
    var fields = new HashMap<String, String>();
    JSON.readTree(answer.body())
        .required("errors")
        .forEach(error -> fields.put(error.required("field").asString(), error.required("code").asString()));
    return fields;
  }

  private static List<String> texts(JsonNode list, String field) {
    var texts = new ArrayList<String>();
    list.forEach(item -> texts.add(item.required(field).asString()));
    return texts;
  }

  private static List<String> texts(JsonNode list) {
    var texts = new ArrayList<String>();
    list.forEach(item -> texts.add(item.asString()));
    return texts;
  }

  private static void waitFor(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private String productOf(OrderId order) {
    return database.queryForObject(
        "SELECT product_id::text FROM catalog.skus WHERE id = ?::uuid", String.class, skuOf(order));
  }

  private String skuOf(OrderId order) {
    return database.queryForObject(
        "SELECT sku_id::text FROM orders.order_items WHERE order_id = ?", String.class, order.value());
  }

  private String choicesOf(OrderId order) {
    return database.queryForObject(
        "SELECT choices FROM orders.order_items WHERE order_id = ?", String.class, order.value());
  }

  private String slugOf(String product) {
    return database.queryForObject("SELECT slug FROM catalog.products WHERE id = ?::uuid", String.class, product);
  }

  private Timestamp deliveredAtOf(OrderId order) {
    return database.queryForObject(
        "SELECT min(at) FROM orders.order_status_history WHERE order_id = ? AND to_status = 'DELIVERED'",
        Timestamp.class,
        order.value());
  }

  private int purchasesOf(OrderId order) {
    return database.queryForObject(
        "SELECT count(*) FROM review.purchases WHERE order_id = ?", Integer.class, order.value());
  }

  private void awaitPurchases(OrderId order, int count) {
    await().atMost(Duration.ofSeconds(20)).until(() -> purchasesOf(order) == count);
  }

  private void awaitAnyPurchaseOf(Person shopper) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                        "SELECT count(*) FROM review.purchases WHERE user_id = ?", Integer.class, shopper.id())
                    > 0);
  }

  private void awaitListener(String listener) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE listener_id = ? AND status NOT IN ('COMPLETED', 'FAILED')
                    """,
                    Boolean.class,
                    listener));
  }

  private int reviews() {
    return database.queryForObject("SELECT count(*) FROM review.reviews", Integer.class);
  }

  private int rowsOf(Person shopper) {
    return database.queryForObject(
        """
        SELECT (SELECT count(*) FROM review.reviews WHERE user_id = ?)
             + (SELECT count(*) FROM review.purchases WHERE user_id = ?)
        """,
        Integer.class,
        shopper.id(),
        shopper.id());
  }

  /** The news that the page of the product shows something else now. */
  private int pageNewsOf(String product) {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'catalog.product_page_outdated' AND serialized_event LIKE ?
        """,
        Integer.class,
        "%" + product + "%");
  }

  /** The news for the website that names the tag of the product's page. */
  private int websiteNewsOf(String product) {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'catalog.tell_website' AND serialized_event LIKE ?
        """,
        Integer.class,
        "%\"product:" + slugOf(product) + "\"%");
  }

  private int waitingForALock() {
    return database.queryForObject(
        "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'",
        Integer.class);
  }

  /**
   * Publishes the shopper's review by hand, as an admin's publication writes it, so that these tests need no admin.
   * ReviewModerationTest publishes through the admin's address.
   */
  private void publish(Person shopper, Instant at) {
    database.update(
        """
        UPDATE review.reviews SET status = 'PUBLISHED', published_at = ?, decided_at = ?, decided_by = ?
         WHERE user_id = ?
        """,
        Timestamp.from(at),
        Timestamp.from(at),
        UUID.randomUUID(),
        shopper.id());
  }

  /** A review of somebody else who received the product, written into review's tables as review writes them. */
  private UUID planted(String product, int rating, String shownAs, String status, Instant publishedAt) {
    UUID order = UUID.randomUUID();
    UUID sku = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    database.update(
        """
        INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
        VALUES (?, ?, ?, ?::uuid, 'Blue, 128 GB', now())
        """,
        order,
        sku,
        user,
        product);
    return database.queryForObject(
        """
        INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                    written_at, changed_at, published_at, rejection_reason, decided_at, decided_by)
        VALUES (?, ?::uuid, ?, ?, ?, 'A title', 'A text.', ?, ?, now(), now(), ?,
                CASE WHEN ? = 'REJECTED' THEN 'ADVERTISING' END,
                CASE WHEN ? <> 'PENDING' THEN now() END,
                CASE WHEN ? <> 'PENDING' THEN uuidv7() END)
        RETURNING id
        """,
        UUID.class,
        user,
        product,
        order,
        sku,
        rating,
        shownAs,
        status,
        publishedAt == null ? null : Timestamp.from(publishedAt),
        status,
        status,
        status);
  }
}
