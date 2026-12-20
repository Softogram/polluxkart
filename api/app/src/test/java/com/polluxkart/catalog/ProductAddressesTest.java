package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Where every product stands, for search engines. */
@IntegrationTest
class ProductAddressesTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String ADDRESSES = "/api/v1/product-addresses";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Browser shopper;
  private Shelf shelf;
  private String phones;
  private String samsung;

  @BeforeEach
  void aShopWithThreePhones() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shopper = new Browser(port);
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    // Not from A to Z.
    shelf.publishedProduct("C", phones, samsung);
    shelf.publishedProduct("A", phones, samsung);
    shelf.publishedProduct("B", phones, samsung);
  }

  @Test
  void itNamesEverythingOnSaleFromAToZ() {
    assertThat(shopper.get(ADDRESSES).body())
        .isEqualTo("{\"items\":[\"samsung-a\",\"samsung-b\",\"samsung-c\"],\"nextCursor\":null}");
  }

  /** The page of each one answers "not found". */
  @Test
  void itNamesNothingThatIsNotOnSale() {
    shelf.product(form("Draft", phones, samsung));
    String gone = shelf.publishedProduct("Gone", phones, samsung);
    done(admin.post(shelf.change(gone, "/archive"), Map.of()));

    assertThat(slugs(read(""))).containsExactly("samsung-a", "samsung-b", "samsung-c");
  }

  @Test
  void anEmptyShopHasNone() {
    Shelf.empty(database);

    assertThat(shopper.get(ADDRESSES).body()).isEqualTo("{\"items\":[],\"nextCursor\":null}");
  }

  /** With a number of products in place of the last address, one would come twice, and one never. */
  @Test
  void nothingIsMissingOrTwiceWhenTheShopChangesOnTheWay() {
    shelf.publishedProduct("D", phones, samsung);
    JsonNode first = read("?size=2");
    assertThat(slugs(first)).containsExactly("samsung-a", "samsung-b");

    shelf.publishedProduct("0", phones, samsung);
    JsonNode second = read("?size=2&cursor=" + first.required("nextCursor").asString());

    assertThat(slugs(second)).containsExactly("samsung-c", "samsung-d");
    assertThat(second.required("nextCursor").isNull()).isTrue();
  }

  @Test
  void itGoesOnBehindAProductThatIsGoneNow() {
    String cursor = read("?size=1").required("nextCursor").asString();
    assertThat(cursor).isEqualTo("samsung-a");
    database.update("UPDATE catalog.products SET status = 'ARCHIVED' WHERE slug = ?", cursor);

    assertThat(slugs(read("?size=1&cursor=" + cursor))).containsExactly("samsung-b");
  }

  /** Every size of a part leads through the whole shop, also one that fits exactly. */
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 5, 10, 11, 1000})
  void allPartsTogetherAreTheWholeShop(int size) {
    Shelf.copy(database, "A", 7);
    var all = new ArrayList<String>();
    String cursor = "";
    for (int parts = 1; cursor != null; parts++) {
      // A part that begins where it began before would never end.
      assertThat(parts).as("parts of %d", size).isLessThanOrEqualTo(10);
      JsonNode part = read("?size=" + size + "&cursor=" + cursor);
      assertThat(slugs(part)).hasSizeBetween(1, size);
      all.addAll(slugs(part));
      cursor = part.required("nextCursor").isNull() ? null : part.required("nextCursor").asString();
    }

    assertThat(all).hasSize(10).doesNotHaveDuplicates();
  }

  /** The website asks without a size. */
  @Test
  void withoutASizeAPartHasAThousand() {
    Shelf.copy(database, "A", 1000);

    JsonNode first = read("");
    assertThat(slugs(first)).hasSize(1000);
    JsonNode second = read("?cursor=" + first.required("nextCursor").asString());
    assertThat(slugs(second)).hasSize(3);
    assertThat(second.required("nextCursor").isNull()).isTrue();
  }

  @Test
  void onePartIsOneQuestionToTheDatabase() {
    assertThat(statements.causedBy(() -> read(""), "catalog")).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"size=0", "size=1001", "size=many", "cursor=A%20B", "cursor=%27--"})
  void itRefusesWhatMakesNoSense(String asked) {
    Answer answer = shopper.get(ADDRESSES + "?" + asked);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
  }

  private static List<String> slugs(JsonNode part) {
    return part.required("items").valueStream().map(JsonNode::asString).toList();
  }

  private JsonNode read(String asked) {
    Answer answer = shopper.get(ADDRESSES + asked);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
