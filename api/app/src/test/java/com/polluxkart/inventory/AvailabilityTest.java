package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.shared.SkuId;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What everybody may learn about the stock of a version: whether a shopper can buy one now, and never how
 * many. Asked by a stranger, without a cookie, as the website asks for the page of a product.
 */
@IntegrationTest
class AvailabilityTest {

  private static final String AVAILABILITY = "/api/v1/availability";
  private static final String STOCK = "/api/v1/admin/inventory/stock";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private InventoryApi inventory;

  private Browser admin;
  private Browser stranger;
  private final String sku = UUID.randomUUID().toString();

  @BeforeEach
  void anAdminAndAStranger() {
    admin = people.admin(port).browser();
    stranger = new Browser(port);
  }

  @Test
  void aVersionThatWasNeverReceivedIsOutOfStock() {
    assertThat(availability(sku)).isEqualTo(one(sku, false));
    // Asking writes nothing.
    assertThat(database.queryForObject(
            "SELECT count(*) FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, sku))
        .isZero();
  }

  /** The answer holds no number at all, so no page can show one that is no longer true. */
  @Test
  void receivedUnitsAreInStockAndNobodyLearnsHowMany() {
    receive(sku, 7);

    Answer answer = stranger.get(AVAILABILITY + "?sku=" + sku);

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    // The whole answer: the version and a yes, and nothing else.
    assertThat(answer.body()).isEqualTo(one(sku, true));
  }

  @Test
  void unitsHeldForOrdersCannotBeBoughtAgain() {
    receive(sku, 2);
    hold(sku, 1);
    assertThat(availability(sku)).as("one is still free").isEqualTo(one(sku, true));

    hold(sku, 1);
    assertThat(availability(sku)).as("both are held").isEqualTo(one(sku, false));

    hold(sku, -1);
    assertThat(availability(sku)).as("one is free again").isEqualTo(one(sku, true));
  }

  @Test
  void aVersionThatSellsOutIsOutOfStockAtOnce() {
    receive(sku, 1);
    assertThat(availability(sku)).isEqualTo(one(sku, true));

    Answer lost =
        admin.postOnce(
            STOCK + "/" + sku + "/adjustments",
            UUID.randomUUID().toString(),
            Map.of("change", -1, "cause", "LOST"));

    assertThat(lost.status()).as(lost.body()).isEqualTo(201);
    assertThat(availability(sku)).isEqualTo(one(sku, false));
  }

  /** A version next to the one that changes keeps its own answer. */
  @Test
  void eachVersionOnceAndInTheOrderAsked() {
    String other = UUID.randomUUID().toString();
    String third = UUID.randomUUID().toString();
    receive(other, 3);

    assertThat(availability(sku, other, sku, third))
        .isEqualTo(
            "{\"items\":[{\"sku\":\"%s\",\"inStock\":false},{\"sku\":\"%s\",\"inStock\":true},{\"sku\":\"%s\",\"inStock\":false}]}"
                .formatted(sku, other, third));
  }

  /** Another service, such as the cart, learns the number. It never shows it to a shopper. */
  @Test
  void otherServicesLearnHowManyCanBeBought() {
    String other = UUID.randomUUID().toString();
    receive(sku, 7);
    receive(other, 2);
    hold(other, 2);
    List<SkuId> asked =
        List.of(sku, other, UUID.randomUUID().toString(), sku).stream()
            .map(id -> new SkuId(UUID.fromString(id)))
            .toList();

    long[] queries = new long[1];
    List<Available> available = new java.util.ArrayList<>();
    queries[0] = statements.causedBy(() -> available.addAll(inventory.available(asked)), "inventory");

    assertThat(available)
        .containsExactly(
            new Available(asked.get(0), 7), new Available(asked.get(1), 0), new Available(asked.get(2), 0));
    assertThat(queries[0]).isEqualTo(1);
    assertThat(inventory.available(List.of())).isEmpty();
  }

  @Test
  void aHundredVersionsTakeOneQuestionAsOneDoes() {
    receive(sku, 1);
    List<String> many =
        IntStream.range(0, 99).mapToObj(i -> UUID.randomUUID().toString()).toList();

    long one = statements.causedBy(() -> stranger.get(AVAILABILITY + "?sku=" + sku), "inventory");
    long hundred =
        statements.causedBy(
            () -> stranger.get(AVAILABILITY + "?sku=" + sku + "&sku=" + String.join("&sku=", many)),
            "inventory");

    assertThat(one).isEqualTo(1);
    assertThat(hundred).isEqualTo(1);
  }

  @Test
  void whatMakesNoSenseIsRefused() {
    String hundredAndOne =
        IntStream.range(0, 101)
            .mapToObj(i -> "sku=" + UUID.randomUUID())
            .reduce((one, other) -> one + "&" + other)
            .orElseThrow();
    for (String query : List.of("", "?sku=", "?sku=abc", "?sku=" + sku + "&sku=1", "?" + hundredAndOne)) {
      Answer answer = stranger.get(AVAILABILITY + query);
      assertThat(answer.status()).as(query).isEqualTo(400);
      assertThat(answer.code()).as(query).isEqualTo("validation_failed");
    }
  }

  /** It changes with every sale, so no proxy and no browser may keep it. */
  @Test
  void theAnswerIsNeverKept() throws Exception {
    receive(sku, 1);
    HttpResponse<String> answer =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + AVAILABILITY + "?sku=" + sku))
                    .build(),
                HttpResponse.BodyHandlers.ofString());

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Cache-Control")).hasValueSatisfying(
        value -> assertThat(value).contains("no-store"));
    assertThat(answer.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * The website asks once for each visit to the page of a product, and passes on the visitor's address. So a
   * flood of pages is limited like a flood of anything else.
   */
  @Test
  void aVisitorWhoAsksTooOftenIsRefused() {
    var flood = new Browser(port, "203.0.113.121");
    // The limit gives back ten a second while this runs, so count until the first refusal. A loop needs an end.
    int accepted = 0;
    Answer answer = flood.get(AVAILABILITY + "?sku=" + sku);
    while (answer.status() == 200 && accepted < 5_000) {
      accepted++;
      answer = flood.get(AVAILABILITY + "?sku=" + sku);
    }

    assertThat(answer.status()).isEqualTo(429);
    assertThat(answer.code()).isEqualTo("rate_limited");
    assertThat(accepted).as("600 a minute").isGreaterThanOrEqualTo(600).isLessThan(5_000);
    assertThat(stranger.get(AVAILABILITY + "?sku=" + sku).status()).as("our own server").isEqualTo(200);
  }

  private String availability(String... versions) {
    Answer answer = stranger.get(AVAILABILITY + "?sku=" + String.join("&sku=", versions));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return answer.body();
  }

  private static String one(String version, boolean inStock) {
    return "{\"items\":[{\"sku\":\"%s\",\"inStock\":%s}]}".formatted(version, inStock);
  }

  private void receive(String version, int quantity) {
    Answer answer =
        admin.postOnce(
            STOCK + "/" + version + "/receipts",
            UUID.randomUUID().toString(),
            Map.of("quantity", quantity));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
  }

  /** As an order will do it, once orders exist: a reservation, or below zero its release. */
  private void hold(String version, int units) {
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?::uuid, ?, 0, ?, gen_random_uuid())
        """,
        version,
        units > 0 ? "RESERVE" : "RELEASE",
        units);
  }
}
