package com.polluxkart.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stars and the count on the cards of a list (#396), asked for as the website asks: one question for all products
 * of the page. The products here have ids of their own that catalog does not know, because review never asks it. The ids
 * of the rows are those of docs/design/test/issue-396-stars-on-cards.md.
 */
@IntegrationTest
class ReviewSummariesTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String SUMMARIES = "/api/v1/reviews/summaries";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private Statements statements;
  @Autowired private JdbcTemplate database;

  private final List<UUID> products = new ArrayList<>();

  @AfterEach
  void withoutTheseReviews() {
    // A review goes with its purchase.
    products.forEach(product -> database.update("DELETE FROM review.purchases WHERE product_id = ?", product));
  }

  /** S1, S2: each product has its own sums over its published reviews, and one without any is not in the answer. */
  @Test
  void eachProductHasTheSumsOfItsOwnPublishedReviews() {
    UUID good = aProductWith("PUBLISHED", 5, 4, 4);
    UUID bad = aProductWith("PUBLISHED", 1);
    UUID half = aProductWith("PUBLISHED", 4, 5);
    // 4.67 and 4.25: rounded to a tenth, half up, and never cut.
    UUID nearly = aProductWith("PUBLISHED", 5, 5, 4);
    UUID quarter = aProductWith("PUBLISHED", 5, 4, 4, 4);
    UUID waits = aProductWith("PENDING", 5, 5);
    UUID refused = aProductWith("REJECTED", 5);
    UUID none = aProductWith("PENDING");
    // What is not published never moves the numbers of a product that has published ones.
    plant(bad, "PENDING", 5);
    plant(bad, "REJECTED", 5);

    Map<UUID, String> sums = summariesOf(good, bad, half, nearly, quarter, waits, refused, none, UUID.randomUUID());

    assertThat(sums)
        .containsOnly(
            Map.entry(good, "3 of 43"),
            Map.entry(bad, "1 of 10"),
            Map.entry(half, "2 of 45"),
            Map.entry(nearly, "3 of 47"),
            Map.entry(quarter, "4 of 43"));
  }

  /** S1: only the product that was asked about, once, however often it was named, and nothing about who wrote. */
  @Test
  void onlyWhatWasAskedForComesBackAndNobodyIsNamed() {
    UUID asked = aProductWith("PUBLISHED", 3);
    aProductWith("PUBLISHED", 5);

    JsonNode items = json(ask(new Browser(port), asked, asked)).required("items");

    assertThat(items).hasSize(1);
    assertThat(items.get(0).propertyNames()).containsExactlyInAnyOrder("product", "count", "averageTenths");
    assertThat(items.get(0).required("product").asString()).isEqualTo(asked.toString());
  }

  /** S3: a hundred products cost the database one question, as one product does. */
  @Test
  void aHundredProductsAreOneQuestion() {
    UUID[] hundred =
        IntStream.range(0, 100).mapToObj(number -> aProductWith("PUBLISHED", 1 + number % 5)).toArray(UUID[]::new);
    var found = new LinkedHashMap<UUID, String>();

    long forOne = statements.causedBy(() -> summariesOf(hundred[0]), "review");
    long forAll = statements.causedBy(() -> found.putAll(summariesOf(hundred)), "review");

    assertThat(found).hasSize(100).containsEntry(hundred[0], "1 of 10").containsEntry(hundred[99], "1 of 50");
    assertThat(forOne).isEqualTo(1);
    assertThat(forAll).isEqualTo(1);
  }

  /** S4: a question about nothing, about more than a hundred products, or about something that is no id. */
  @Test
  void aQuestionThatMakesNoSenseIsRefused() {
    UUID[] tooMany = Stream.generate(UUID::randomUUID).limit(101).toArray(UUID[]::new);
    var stranger = new Browser(port);

    for (Answer answer :
        List.of(
            stranger.get(SUMMARIES),
            stranger.get(SUMMARIES + "?product="),
            stranger.get(SUMMARIES + "?product=galaxy"),
            ask(stranger, tooMany))) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("validation_failed");
    }
  }

  /** S5: the website keeps one answer for everybody, so it is the same whoever asks. */
  @Test
  void everybodyReadsTheSame() {
    UUID product = aProductWith("PUBLISHED", 2, 5);

    String forAStranger = ask(new Browser(port), product).body();

    assertThat(ask(people.shopper(port).browser(), product).body()).isEqualTo(forAStranger);
    assertThat(ask(people.admin(port).browser(), product).body()).isEqualTo(forAStranger);
  }

  // Helpers

  private static Answer ask(Browser browser, UUID... asked) {
    return browser.get(
        SUMMARIES + Stream.of(asked).map(id -> "product=" + id).collect(Collectors.joining("&", "?", "")));
  }

  /** By product, such as "3 of 43" for three reviews with 4.3 stars. */
  private Map<UUID, String> summariesOf(UUID... asked) {
    var sums = new LinkedHashMap<UUID, String>();
    json(ask(new Browser(port), asked))
        .required("items")
        .forEach(
            item ->
                sums.put(
                    UUID.fromString(item.required("product").asString()),
                    item.required("count").asLong() + " of " + item.required("averageTenths").asInt()));
    return sums;
  }

  private static JsonNode json(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private UUID aProductWith(String status, int... ratings) {
    UUID product = UUID.randomUUID();
    products.add(product);
    for (int rating : ratings) {
      plant(product, status, rating);
    }
    return product;
  }

  /** A review of somebody who received the product, written into review's tables as review writes them. */
  private void plant(UUID product, String status, int rating) {
    UUID order = UUID.randomUUID();
    UUID sku = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    database.update(
        """
        INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
        VALUES (?, ?, ?, ?, 'Blue, 128 GB', now())
        """,
        order,
        sku,
        user,
        product);
    database.update(
        """
        INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                    written_at, changed_at, published_at, rejection_reason, decided_at, decided_by)
        VALUES (?, ?, ?, ?, ?, 'A title', 'A text.', 'Reader', ?, now(), now(),
                CASE WHEN ? = 'PUBLISHED' THEN now() END,
                CASE WHEN ? = 'REJECTED' THEN 'ADVERTISING' END,
                CASE WHEN ? <> 'PENDING' THEN now() END,
                CASE WHEN ? <> 'PENDING' THEN uuidv7() END)
        """,
        user,
        product,
        order,
        sku,
        rating,
        status,
        status,
        status,
        status,
        status);
  }
}
