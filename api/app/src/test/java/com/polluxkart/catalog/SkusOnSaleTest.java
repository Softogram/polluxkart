package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.CATEGORIES;
import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The versions that shoppers can buy, which the page of low stock reads. A version that is missed here is
 * never reported as low, so the list must hold every one of them, and nothing else.
 */
@IntegrationTest
class SkusOnSaleTest {

  private static final String ON_SALE = "/api/v1/admin/catalog/skus/on-sale";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Shelf shelf;
  private String phones;
  private String cables;
  private String samsung;
  private String colour;
  private String storage;

  @BeforeEach
  void anEmptyShop() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    cables = shelf.category("Cables");
    samsung = shelf.brand("Samsung");
    // Added in the other order, then moved, so that the order of the fields is not the order of their ids.
    storage = variant("Storage", "128 GB", "256 GB");
    colour = variant("Colour", "Black", "Blue");
    done(admin.post(CATEGORIES + "/" + phones + "/fields/" + colour + "/move-up", Map.of()));
  }

  @Test
  void itHoldsTheVersionsThatShoppersCanBuyAndNothingElse() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    addVersion(a56, "A56-BLK-128", Map.of(colour, "Black", storage, "128 GB"), true);
    addVersion(a56, "A56-BLU-256", Map.of(colour, "Blue", storage, "256 GB"), false);
    publish(a56);
    shelf.publishedProduct("USB C cable", cables, samsung);
    String draft = shelf.product(form("Galaxy A07", phones, samsung));
    addVersion(draft, "A07", Map.of(colour, "Black", storage, "128 GB"), true);
    String old = shelf.publishedProduct("Lightning cable", cables, samsung);
    done(admin.post(shelf.change(old, "/archive"), Map.of()));

    List<JsonNode> all = all(100);

    assertThat(all)
        .extracting(SkusOnSaleTest::lineOf)
        .containsExactlyInAnyOrder(
            "A56-BLK-128 Galaxy A56: Black, 128 GB", "USB-C-CABLE USB C cable: ");
    JsonNode black =
        all.stream()
            .filter(one -> one.path("code").asString().equals("A56-BLK-128"))
            .findFirst()
            .orElseThrow();
    assertThat(black.path("sku").asString()).isEqualTo(shelf.skuOf(a56, 0));
    assertThat(black.path("product").asString()).isEqualTo(a56);
    // A product with one version has no choices, and says so with an empty text, not with null.
    assertThat(all)
        .filteredOn(one -> one.path("code").asString().equals("USB-C-CABLE"))
        .singleElement()
        .satisfies(cable -> assertThat(cable.path("choices").isNull()).isFalse());
  }

  /** As the shop shows it: the first picture that shows the version, else the first one. */
  @Test
  void eachBringsThePictureOfItsVersion() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    addVersion(a56, "A56-BLK-128", Map.of(colour, "Black", storage, "128 GB"), true);
    addVersion(a56, "A56-BLU-256", Map.of(colour, "Blue", storage, "256 GB"), true);
    var blue = shown(shelf.picture(), "Galaxy A56 in blue");
    blue.putAll(Map.of("field", colour, "value", "Blue"));
    done(shelf.illustrate(a56, shown(shelf.picture(), "Galaxy A56 from the front"), blue));
    done(admin.post(shelf.change(a56, "/publish"), Map.of()));

    List<JsonNode> all = all(100);

    JsonNode pictures = shelf.read(a56).required("pictures");
    assertThat(pictureOf(all, "A56-BLK-128")).isEqualTo(pictures.get(0).required("files"));
    assertThat(pictureOf(all, "A56-BLU-256")).isEqualTo(pictures.get(1).required("files"));
  }

  /** A version that is switched off later, or a product that is taken off sale, leaves the list. */
  @Test
  void itFollowsWhatAdminsChange() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    addVersion(a56, "A56-BLK-128", Map.of(colour, "Black", storage, "128 GB"), true);
    addVersion(a56, "A56-BLU-256", Map.of(colour, "Blue", storage, "256 GB"), true);
    publish(a56);
    assertThat(all(100)).hasSize(2);

    var off = sku("A56-BLU-256", 29_999_00, Map.of(colour, "Blue", storage, "256 GB"));
    off.put("active", false);
    done(admin.put(shelf.change(a56, "/skus/" + shelf.skuOf(a56, 1)), off));
    assertThat(all(100)).extracting(one -> one.path("code").asString()).containsExactly("A56-BLK-128");

    done(admin.post(shelf.change(a56, "/archive"), Map.of()));
    assertThat(all(100)).isEmpty();
  }

  @Test
  void itComesInPagesOfAHundredInTheOrderOfTheIds() {
    shelf.publishedProduct("USB C cable", cables, samsung);
    Shelf.copy(database, "USB C cable", 249);

    List<JsonNode> pages = pages(null, null);

    assertThat(pages).extracting(page -> page.required("items").size()).containsExactly(100, 100, 50);
    List<String> ids = idsIn(pages);
    assertThat(ids).hasSize(250).doesNotHaveDuplicates();
    // UUIDs of version 7 sort by their text as PostgreSQL sorts them.
    assertThat(ids).isSortedAccordingTo(Comparator.naturalOrder());
    assertThat(pages.getLast().path("nextCursor").isNull()).isTrue();
  }

  @Test
  void aFullLastPageIsTheLast() {
    shelf.publishedProduct("USB C cable", cables, samsung);
    Shelf.copy(database, "USB C cable", 3);

    JsonNode first = page(null, 2);
    JsonNode second = page(first.path("nextCursor").asString(), 2);

    assertThat(second.required("items").size()).isEqualTo(2);
    assertThat(second.path("nextCursor").isNull()).isTrue();
  }

  /** It has a larger id, so it comes on a later page. Nothing is missed, and nothing comes twice. */
  @Test
  void aVersionAddedOnTheWayIsNotMissed() {
    shelf.publishedProduct("USB C cable", cables, samsung);
    Shelf.copy(database, "USB C cable", 4);

    JsonNode first = page(null, 2);
    shelf.publishedProduct("Lightning cable", cables, samsung);
    List<JsonNode> pages = new ArrayList<>(List.of(first));
    pages.addAll(pages(first.path("nextCursor").asString(), 2));

    List<JsonNode> items = itemsIn(pages);
    assertThat(items).extracting(item -> item.path("sku").asString()).hasSize(6).doesNotHaveDuplicates();
    assertThat(items.getLast().path("productName").asString()).isEqualTo("Lightning cable");
  }

  @Test
  void aPageOfAHundredTakesNoMoreQuestionsThanAPageOfOne() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    addVersion(a56, "A56-BLK-128", Map.of(colour, "Black", storage, "128 GB"), true);
    publish(a56);
    Shelf.copy(database, "Galaxy A56", 120);

    long one = statements.causedBy(() -> page(null, 1), "catalog");
    long hundred = statements.causedBy(() -> page(null, 100), "catalog");

    assertThat(hundred).isEqualTo(one);
  }

  @Test
  void anEmptyShopHasAnEmptyList() {
    JsonNode page = page(null, 100);

    assertThat(page.required("items")).isEmpty();
    assertThat(page.path("nextCursor").isNull()).isTrue();
  }

  @Test
  void aCursorOrSizeThatMakesNoSenseIsRefused() {
    for (String query : List.of("?cursor=abc", "?size=0", "?size=101")) {
      Answer answer = admin.get(ON_SALE + query);
      assertThat(answer.status()).as(query).isEqualTo(400);
    }
  }

  private String variant(String label, String... choices) {
    return shelf.field(phones, "CHOICE", label, Map.of("variant", true, "choices", List.of(choices)));
  }

  private void addVersion(String product, String code, Map<String, String> options, boolean active) {
    var version = sku(code, 29_999_00, options);
    version.put("active", active);
    done(admin.post(shelf.change(product, "/skus"), version));
  }

  private void publish(String product) {
    done(shelf.illustrate(product, shown(shelf.picture(), "From the front")));
    done(admin.post(shelf.change(product, "/publish"), Map.of()));
  }

  /** @param size null for the size that the API chooses */
  private JsonNode page(String cursor, Integer size) {
    var query = new ArrayList<String>();
    if (cursor != null) {
      query.add("cursor=" + cursor);
    }
    if (size != null) {
      query.add("size=" + size);
    }
    Answer answer = admin.get(ON_SALE + "?" + String.join("&", query));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Every page from this cursor on, or from the first page. */
  private List<JsonNode> pages(String cursor, Integer size) {
    var all = new ArrayList<JsonNode>();
    String next = cursor;
    for (int page = 0; page < 20; page++) {
      JsonNode answer = page(next, size);
      all.add(answer);
      if (answer.path("nextCursor").isNull()) {
        return all;
      }
      next = answer.path("nextCursor").asString();
    }
    throw new AssertionError("the list does not end");
  }

  private List<JsonNode> all(int size) {
    return itemsIn(pages(null, size));
  }

  private static List<JsonNode> itemsIn(List<JsonNode> pages) {
    return pages.stream().flatMap(page -> page.required("items").valueStream()).toList();
  }

  private static List<String> idsIn(List<JsonNode> pages) {
    return itemsIn(pages).stream().map(item -> item.path("sku").asString()).toList();
  }

  private static JsonNode pictureOf(List<JsonNode> items, String code) {
    return items.stream()
        .filter(one -> one.path("code").asString().equals(code))
        .findFirst()
        .orElseThrow()
        .required("picture")
        .required("files");
  }

  /** Such as "A56-BLK-128 Galaxy A56: Black, 128 GB". */
  private static String lineOf(JsonNode item) {
    return "%s %s: %s"
        .formatted(
            item.path("code").asString(),
            item.path("productName").asString(),
            item.path("choices").asString());
  }
}
