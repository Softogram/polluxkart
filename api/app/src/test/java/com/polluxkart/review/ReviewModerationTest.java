package com.polluxkart.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Receiving;
import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An admin publishes a review, or does not with a reason, and takes a published one down (#161), asked for as the
 * website asks. The reviews are written by shoppers whose orders the admin's addresses delivered, as in #160, except
 * where a test needs many. The ids are those of docs/design/test/issue-161-review-moderation.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReviewModerationTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String ADMIN = "/api/v1/admin/reviews";
  private static final String MINE = "/api/v1/reviews/mine/";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Receiving receiving;
  private Person admin;

  @BeforeEach
  void aPhoneACourierAndAnAdmin() {
    noReviews();
    receiving = new Receiving(shop, people, port);
    admin = receiving.admin();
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

  // Deciding

  /** D1, D7, C1, Q4: a review of one star is published, counted and shown like any other, once. */
  @Test
  void aReviewOfOneStarIsPublishedAndCountedOnce(CapturedOutput output) {
    Person priya = receiving.shopper();
    String product = reviewed(priya, 1, "Stopped charging", "It stopped charging after a week.");
    int newsBefore = websiteNewsOf(product);

    JsonNode waiting = theQueue().required("items").get(0);
    assertThat(waiting.required("status").asString()).isEqualTo("PENDING");
    assertThat(waiting.required("rating").asInt()).isEqualTo(1);
    assertThat(waiting.required("title").asString()).isEqualTo("Stopped charging");
    assertThat(waiting.required("text").asString()).isEqualTo("It stopped charging after a week.");
    assertThat(waiting.required("shownAs").asString()).isEqualTo("Priya");
    assertThat(waiting.required("revision").asInt()).isEqualTo(1);
    assertThat(waiting.required("productId").asString()).isEqualTo(product);
    assertThat(waiting.required("product").required("slug").asString()).isEqualTo(slugOf(product));
    assertThat(waiting.required("product").required("name").asString()).isNotBlank();
    assertThat(waiting.required("decidedAt").isNull()).isTrue();
    assertThat(waiting.required("decidedBy").isNull()).isTrue();
    assertThat(waiting.propertyNames())
        .as("nothing of the shopper's account or order")
        .doesNotContain("userId", "user", "email", "orderId", "order");
    assertThat(onItsCard(product)).as("a review that waits is on no card (#396)").isEmpty();
    String review = waiting.required("id").asString();

    JsonNode published = json(publish(admin, review, "PENDING", 1), 200);

    assertThat(published.required("status").asString()).isEqualTo("PUBLISHED");
    assertThat(published.required("rejectionReason").isNull()).isTrue();
    assertThat(published.required("publishedAt").isNull()).isFalse();
    assertThat(published.required("decidedAt").asString()).isEqualTo(published.required("publishedAt").asString());
    assertThat(published.required("decidedBy").asString()).isEqualTo(admin.id().toString());
    JsonNode page = json(new Browser(port).get("/api/v1/reviews?product=" + product), 200);
    assertThat(page.required("summary").required("count").asLong()).isEqualTo(1);
    assertThat(page.required("summary").required("averageTenths").asInt()).isEqualTo(10);
    assertThat(page.required("items").get(0).required("title").asString()).isEqualTo("Stopped charging");
    assertThat(onItsCard(product)).as("one star counts on the card like any other (#396)").isEqualTo("1 of 10");
    awaitWebsiteNews(product, newsBefore + 1);

    // A second press, after an answer that never came, is the same publication.
    assertThat(json(publish(admin, review, "PENDING", 1), 200)).isEqualTo(published);
    awaitListener("audit.write");
    awaitListener("catalog.product_page_outdated");
    assertThat(AuditLog.of(database, admin, review, 1)).containsExactly("REVIEW_PUBLISHED REVIEW_STATUS PENDING->PUBLISHED");
    assertThat(entriesOf(review)).isEqualTo(1);
    assertThat(websiteNewsOf(product)).isEqualTo(newsBefore + 1);
    assertThat(Logs.withEvent(output, "review_published"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("reviewId").asString()).isEqualTo(review));
    Logs.assertNeverMention(output, "Stopped charging", "after a week");
  }

  /** D2, D5, D6, D7: the shopper reads the reason, nobody else reads anything, and a change makes it wait again. */
  @Test
  void aReviewThatIsNotPublishedSaysWhyToItsShopperOnly(CapturedOutput output) {
    Person priya = receiving.shopper();
    String product = reviewed(priya, 5, "Call me", "Call me on 98765 43210 for a cheaper one.");
    String review = theOnlyReview();
    int newsBefore = pageNewsOf(product);

    JsonNode rejected = json(reject(admin, review, "PENDING", 1, "PERSONAL_DETAILS"), 200);

    assertThat(rejected.required("status").asString()).isEqualTo("REJECTED");
    assertThat(rejected.required("rejectionReason").asString()).isEqualTo("PERSONAL_DETAILS");
    assertThat(rejected.required("publishedAt").isNull()).isTrue();
    assertThat(rejected.required("decidedBy").asString()).isEqualTo(admin.id().toString());
    JsonNode own = json(priya.browser().get(MINE + product), 200).required("review");
    assertThat(own.required("status").asString()).isEqualTo("REJECTED");
    assertThat(own.required("rejectionReason").asString()).isEqualTo("PERSONAL_DETAILS");
    JsonNode page = json(new Browser(port).get("/api/v1/reviews?product=" + product), 200);
    assertThat(page.required("summary").isNull()).isTrue();
    assertThat(page.required("items")).isEmpty();
    assertThat(onItsCard(product)).as("a review that was not published is on no card (#396)").isEmpty();

    // Another reason, as an admin who chose the wrong one first.
    JsonNode again = json(reject(admin, review, "REJECTED", 1, "ADVERTISING"), 200);
    assertThat(again.required("rejectionReason").asString()).isEqualTo("ADVERTISING");
    assertThat(AuditLog.of(database, admin, review, 2))
        .containsExactly(
            "REVIEW_REJECTED REVIEW_REJECTION_REASON null->PERSONAL_DETAILS, REVIEW_STATUS PENDING->REJECTED",
            "REVIEW_REJECTED REVIEW_REJECTION_REASON PERSONAL_DETAILS->ADVERTISING");
    awaitListener("catalog.product_page_outdated");
    assertThat(pageNewsOf(product)).as("nobody saw it, so no page changed").isEqualTo(newsBefore);

    // The shopper takes the phone number out.
    json(priya.browser().put(MINE + product, form(5, "Call me", "Works well.")), 200);
    JsonNode changed = json(admin.browser().get(ADMIN + "/" + review), 200);
    assertThat(changed.required("status").asString()).isEqualTo("PENDING");
    assertThat(changed.required("revision").asInt()).isEqualTo(2);
    assertThat(changed.required("rejectionReason").isNull()).isTrue();
    assertThat(changed.required("decidedAt").isNull()).isTrue();
    assertThat(changed.required("decidedBy").isNull()).isTrue();
    assertThat(json(priya.browser().get(MINE + product), 200).required("review").required("rejectionReason").isNull())
        .isTrue();
    Logs.assertNeverMention(output, "98765", "Call me", "cheaper");
  }

  /** D3, D4, D7: a published review taken down leaves the page at once, and can come back. */
  @Test
  void aPublishedReviewTakenDownLeavesThePageAndCanComeBack() {
    Person priya = receiving.shopper();
    String product = reviewed(priya, 4, "Good phone", "Bright screen.");
    String review = theOnlyReview();
    int newsBefore = websiteNewsOf(product);
    json(publish(admin, review, "PENDING", 1), 200);
    awaitWebsiteNews(product, newsBefore + 1);

    JsonNode down = json(reject(admin, review, "PUBLISHED", 1, "ABUSIVE"), 200);

    assertThat(down.required("status").asString()).isEqualTo("REJECTED");
    assertThat(down.required("publishedAt").isNull()).isTrue();
    JsonNode page = json(new Browser(port).get("/api/v1/reviews?product=" + product), 200);
    assertThat(page.required("summary").isNull()).isTrue();
    assertThat(onItsCard(product)).as("a review that was taken down leaves the card (#396)").isEmpty();
    awaitWebsiteNews(product, newsBefore + 2);
    assertThat(json(priya.browser().get(MINE + product), 200).required("review").required("rejectionReason").asString())
        .isEqualTo("ABUSIVE");

    JsonNode back = json(publish(admin, review, "REJECTED", 1), 200);

    assertThat(back.required("status").asString()).isEqualTo("PUBLISHED");
    assertThat(back.required("rejectionReason").isNull()).isTrue();
    assertThat(json(new Browser(port).get("/api/v1/reviews?product=" + product), 200).required("summary").required("count").asLong())
        .isEqualTo(1);
    awaitWebsiteNews(product, newsBefore + 3);
    assertThat(AuditLog.of(database, admin, review, 3))
        .containsExactly(
            "REVIEW_PUBLISHED REVIEW_STATUS PENDING->PUBLISHED",
            "REVIEW_TAKEN_DOWN REVIEW_REJECTION_REASON null->ABUSIVE, REVIEW_STATUS PUBLISHED->REJECTED",
            "REVIEW_PUBLISHED REVIEW_REJECTION_REASON ABUSIVE->null, REVIEW_STATUS REJECTED->PUBLISHED");
  }

  // Two at once, and twice

  /** C2, C3: two admins at the same moment take turns on the review. */
  @Test
  void twoAdminsAtTheSameMomentTakeTurns() throws Exception {
    Person other = people.admin(port);
    Person priya = receiving.shopper();
    Person vikram = receiving.shopper();
    String product = reviewed(priya, 2, "Heavy", "A heavy phone.");
    reviewed(vikram, 3, "Fine", "A fine phone.");
    String first = reviewOf(priya);
    String second = reviewOf(vikram);

    List<Answer> both =
        Browser.atOnce(() -> publish(admin, first, "PENDING", 1), () -> publish(other, first, "PENDING", 1));

    assertThat(both).extracting(Answer::status).containsExactly(200, 200);
    awaitListener("audit.write");
    assertThat(entriesOf(first)).as("the same decision counts once").isEqualTo(1);

    List<Answer> different =
        Browser.atOnce(
            () -> publish(admin, second, "PENDING", 1), () -> reject(other, second, "PENDING", 1, "ABUSIVE"));

    assertThat(different).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
    Answer refused = different.stream().filter(answer -> answer.status() == 409).findFirst().orElseThrow();
    assertThat(refused.code()).isEqualTo("review_decided");
    String status =
        database.queryForObject("SELECT status FROM review.reviews WHERE id = ?::uuid", String.class, second);
    assertThat(status).isEqualTo(different.get(0).status() == 200 ? "PUBLISHED" : "REJECTED");
    awaitListener("audit.write");
    assertThat(entriesOf(second)).isEqualTo(1);
    JsonNode page = json(new Browser(port).get("/api/v1/reviews?product=" + product), 200);
    assertThat(page.required("summary").required("count").asLong()).isEqualTo(status.equals("PUBLISHED") ? 2 : 1);
  }

  /** C4, C5, C6, A2: a decision about words that changed, about nothing, or that makes no sense changes nothing. */
  @Test
  void aDecisionThatDoesNotFitChangesNothing() {
    Person priya = receiving.shopper();
    String product = reviewed(priya, 5, "Great", "Great phone.");
    String review = theOnlyReview();
    json(priya.browser().put(MINE + product, form(1, "Broke", "It broke on day two.")), 200);

    assertThat(publish(admin, review, "PENDING", 1).code()).as("C4").isEqualTo("review_changed");
    assertThat(publish(admin, review, "PENDING", 1).status()).isEqualTo(409);
    assertThat(publish(admin, UUID.randomUUID().toString(), "PENDING", 1).code())
        .as("C5")
        .isEqualTo("review_not_found");
    assertThat(publish(admin, review, "PUBLISHED", 2).code()).as("C6").isEqualTo("malformed_body");
    assertThat(admin.browser().put(ADMIN + "/" + review + "/rejection", Map.of("from", "PENDING", "revision", 2)).code())
        .isEqualTo("validation_failed");
    assertThat(reject(admin, review, "PENDING", 2, "NEGATIVE").code()).isEqualTo("malformed_body");
    assertThat(publish(admin, review, "PENDING", 0).code()).isEqualTo("validation_failed");
    Answer byTheShopper = publish(priya, review, "PENDING", 2);
    assertThat(byTheShopper.status()).as("A2").isEqualTo(403);
    assertThat(byTheShopper.code()).isEqualTo("forbidden");

    // The shopper deletes it while the admin reads it.
    assertThat(priya.browser().delete(MINE + product).status()).isEqualTo(204);
    assertThat(reject(admin, review, "PENDING", 2, "ABUSIVE").code()).isEqualTo("review_not_found");
    assertThat(admin.browser().get(ADMIN + "/" + review).code()).isEqualTo("review_not_found");
    awaitListener("audit.write");
    assertThat(entriesOf(review)).isZero();
  }

  // The queue

  /** Q1, Q3: the queue begins with the review that waited longest, and the filters hold. */
  @Test
  void theQueueBeginsWithTheReviewThatWaitedLongest() {
    String phone = aProduct();
    Instant start = Instant.now().minusSeconds(3_600);
    String oldest = planted(phone, "PENDING", start);
    String middle = planted(phone, "PENDING", start.plusSeconds(60));
    String newest = planted(phone, "PENDING", start.plusSeconds(120));
    String published = planted(phone, "PUBLISHED", start.plusSeconds(30));
    String rejected = planted(phone, "REJECTED", start.plusSeconds(90));
    String elsewhere = UUID.randomUUID().toString();
    String unknown = planted(elsewhere, "PENDING", start.plusSeconds(10));

    assertThat(idsOf(list("?status=PENDING&product=" + phone))).containsExactly(oldest, middle, newest);
    assertThat(idsOf(list("?status=PENDING&product=" + phone + "&sort=NEWEST"))).containsExactly(newest, middle, oldest);
    assertThat(idsOf(list("?status=PUBLISHED"))).containsExactly(published);
    assertThat(idsOf(list("?status=REJECTED"))).containsExactly(rejected);
    assertThat(idsOf(list(""))).containsExactly(oldest, unknown, published, middle, rejected, newest);
    JsonNode other = list("?product=" + elsewhere);
    assertThat(idsOf(other)).containsExactly(unknown);
    assertThat(other.required("items").get(0).required("product").isNull())
        .as("a product that catalog does not know")
        .isTrue();
  }

  /** Q2, Q5: pages of 20 in one order that holds across pages, also for reviews of one moment; unknown filters. */
  @Test
  void theQueueComesInPages() {
    String phone = aProduct();
    Instant start = Instant.now().minusSeconds(3_600);
    List<String> planted = new ArrayList<>();
    for (int review = 0; review < 25; review++) {
      // All at one moment, so that only the ids decide, also which come on the first page.
      planted.add(planted(phone, "PENDING", start));
    }
    // The first ten are written once more, so the table holds them behind the others.
    for (String review : planted.subList(0, 10)) {
      database.update("UPDATE review.reviews SET shown_as = 'Reader again' WHERE id = ?::uuid", review);
    }
    // By the id, as PostgreSQL compares two ids, byte by byte.
    List<String> oldestFirst = planted.stream().sorted().toList();

    JsonNode first = list("?status=PENDING");
    JsonNode second = list("?status=PENDING&page=2");

    assertThat(first.required("totalItems").asLong()).isEqualTo(25);
    assertThat(first.required("totalPages").asInt()).isEqualTo(2);
    assertThat(first.required("size").asInt()).isEqualTo(20);
    assertThat(idsOf(first)).containsExactlyElementsOf(oldestFirst.subList(0, 20));
    assertThat(idsOf(second)).containsExactlyElementsOf(oldestFirst.subList(20, 25));
    List<String> newestFirst = oldestFirst.reversed();
    assertThat(idsOf(list("?status=PENDING&sort=NEWEST"))).containsExactlyElementsOf(newestFirst.subList(0, 20));
    assertThat(idsOf(list("?status=PENDING&sort=NEWEST&page=2")))
        .containsExactlyElementsOf(newestFirst.subList(20, 25));
    assertThat(idsOf(list("?status=PENDING&page=3"))).isEmpty();
    assertThat(admin.browser().get(ADMIN + "?size=101").code()).isEqualTo("validation_failed");
    assertThat(admin.browser().get(ADMIN + "?sort=STARS").code()).isEqualTo("validation_failed");
    assertThat(admin.browser().get(ADMIN + "?status=HIDDEN").code()).isEqualTo("validation_failed");
  }

  // In the database

  /** B1, B2: the table holds the reason, the decision and its admin together. */
  @Test
  void theTableRefusesADecisionThatDoesNotHoldTogether() {
    String review = planted(aProduct(), "PENDING", Instant.now());

    for (String wrong :
        List.of(
            "status = 'REJECTED', decided_at = now(), decided_by = uuidv7()",
            "status = 'PUBLISHED', published_at = now(), decided_at = now(), decided_by = uuidv7(),"
                + " rejection_reason = 'ABUSIVE'",
            "status = 'PUBLISHED', published_at = now()",
            "status = 'REJECTED', rejection_reason = 'ABUSIVE', decided_at = now()",
            "rejection_reason = 'ABUSIVE'",
            "status = 'REJECTED', rejection_reason = 'NEGATIVE', decided_at = now(), decided_by = uuidv7()",
            "revision = 0")) {
      assertThatThrownBy(
              () -> database.update("UPDATE review.reviews SET " + wrong + " WHERE id = ?::uuid", review))
          .as(wrong)
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  // Helpers

  /** The shopper's order is delivered, and they review its product. Returns the product. */
  private String reviewed(Person shopper, int rating, String title, String text) {
    OrderId order = receiving.delivered(shopper);
    String product = productOf(order);
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                        "SELECT count(*) FROM review.purchases WHERE order_id = ?", Integer.class, order.value())
                    > 0);
    json(shopper.browser().post(MINE + product, form(rating, title, text)), 201);
    return product;
  }

  private static Map<String, Object> form(int rating, String title, String text) {
    Map<String, Object> form = new HashMap<>();
    form.put("rating", rating);
    form.put("title", title);
    form.put("text", text);
    form.put("shownAs", "Priya");
    return form;
  }

  /** What the product's card shows in a list, such as "1 of 10" for one review with 1.0 stars, or nothing (#396). */
  private String onItsCard(String product) {
    JsonNode items = json(new Browser(port).get("/api/v1/reviews/summaries?product=" + product), 200).required("items");
    return items.isEmpty()
        ? ""
        : items.get(0).required("count").asLong() + " of " + items.get(0).required("averageTenths").asInt();
  }

  private Answer publish(Person who, String review, String from, int revision) {
    return who.browser().put(ADMIN + "/" + review + "/publication", Map.of("from", from, "revision", revision));
  }

  private Answer reject(Person who, String review, String from, int revision, String reason) {
    return who.browser()
        .put(ADMIN + "/" + review + "/rejection", Map.of("from", from, "revision", revision, "reason", reason));
  }

  private JsonNode theQueue() {
    return list("?status=PENDING");
  }

  private JsonNode list(String query) {
    return json(admin.browser().get(ADMIN + query), 200);
  }

  private static List<String> idsOf(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.required("items").forEach(item -> ids.add(item.required("id").asString()));
    return ids;
  }

  private String theOnlyReview() {
    return database.queryForObject("SELECT id::text FROM review.reviews", String.class);
  }

  private String reviewOf(Person shopper) {
    return database.queryForObject("SELECT id::text FROM review.reviews WHERE user_id = ?", String.class, shopper.id());
  }

  private String aProduct() {
    return database.queryForObject("SELECT id::text FROM catalog.products ORDER BY id LIMIT 1", String.class);
  }

  private String productOf(OrderId order) {
    return database.queryForObject(
        """
        SELECT s.product_id::text FROM orders.order_items i JOIN catalog.skus s ON s.id = i.sku_id
         WHERE i.order_id = ?
        """,
        String.class,
        order.value());
  }

  private String slugOf(String product) {
    return database.queryForObject("SELECT slug FROM catalog.products WHERE id = ?::uuid", String.class, product);
  }

  /** Every entry about the review, whoever wrote it. */
  private int entriesOf(String review) {
    return database.queryForObject("SELECT count(*) FROM audit.audit_log WHERE subject = ?", Integer.class, review);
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

  private void awaitWebsiteNews(String product, int count) {
    await().atMost(Duration.ofSeconds(20)).until(() -> websiteNewsOf(product) == count);
  }

  /** A review of somebody else who received the product, last written at that moment, decided as its status says. */
  private String planted(String product, String status, Instant changedAt) {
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
    Timestamp at = Timestamp.from(changedAt);
    return database.queryForObject(
        """
        INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                    written_at, changed_at, published_at, rejection_reason, decided_at, decided_by)
        VALUES (?, ?::uuid, ?, ?, 3, 'A title', 'A text.', 'Reader', ?, ?, ?,
                CASE WHEN ? = 'PUBLISHED' THEN now() END,
                CASE WHEN ? = 'REJECTED' THEN 'ADVERTISING' END,
                CASE WHEN ? <> 'PENDING' THEN now() END,
                CASE WHEN ? <> 'PENDING' THEN uuidv7() END)
        RETURNING id::text
        """,
        String.class,
        user,
        product,
        order,
        sku,
        status,
        at,
        at,
        status,
        status,
        status,
        status);
  }

  private static JsonNode json(Answer answer, int status) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    return JSON.readTree(answer.body());
  }
}
