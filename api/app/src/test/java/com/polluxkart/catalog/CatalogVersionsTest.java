package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What other services, such as the cart, learn about versions, and what a card learns about its one version. */
@IntegrationTest
class CatalogVersionsTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private CatalogApi catalog;

  private Browser admin;
  private Shelf shelf;
  private String phones;
  private String samsung;
  private String colour;

  @BeforeEach
  void aShop() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    colour =
        shelf.field(
            phones,
            "CHOICE",
            "Colour",
            Map.of("variant", true, "filterable", true, "choices", List.of("Black", "Blue")));
  }

  @Test
  void eachKnownVersionOnceInTheOrderAskedWithWhetherItIsOnSale() {
    String storage =
        shelf.field(
            phones, "CHOICE", "Storage", Map.of("variant", true, "choices", List.of("128 GB", "256 GB")));
    // A third, so that the order of the fields is neither that of the choices nor its reverse.
    String finish =
        shelf.field(phones, "CHOICE", "Finish", Map.of("variant", true, "choices", List.of("Matte", "Gloss")));
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BK", 29_999_00, Map.of(colour, "Black", storage, "128 GB", finish, "Matte"))));
    var off = sku("A56-BL", 31_999_00, Map.of(colour, "Blue", storage, "256 GB", finish, "Gloss"));
    off.put("active", false);
    done(admin.post(shelf.change(a56, "/skus"), off));
    done(shelf.illustrate(a56, shown(shelf.picture(), "Galaxy A56, the box")));
    done(admin.post(shelf.change(a56, "/publish"), Map.of()));
    String draft = shelf.product(form("Galaxy A99", phones, samsung));
    done(admin.post(shelf.change(draft, "/skus"), sku("A99", 10_000_00, Map.of(colour, "Black", storage, "128 GB", finish, "Matte"))));
    String archived = shelf.publishedProduct("Galaxy A17", shelf.category("Old phones"), samsung);
    done(admin.post(shelf.change(archived, "/archive"), Map.of()));
    SkuId black = versionOf(a56, 0);
    SkuId blue = versionOf(a56, 1);
    SkuId ofADraft = versionOf(draft, 0);
    SkuId ofTheArchived = versionOf(archived, 0);
    SkuId unknown = new SkuId(UUID.randomUUID());

    List<CatalogVersion> versions =
        catalog.versions(List.of(blue, unknown, black, ofADraft, blue, ofTheArchived));

    assertThat(versions).extracting(CatalogVersion::sku).containsExactly(blue, black, ofADraft, ofTheArchived);
    assertThat(versions).extracting(CatalogVersion::onSale).containsExactly(false, true, false, false);
    CatalogVersion one = versions.get(1);
    assertThat(one.slug()).isEqualTo("samsung-galaxy-a56");
    assertThat(one.name()).isEqualTo("Galaxy A56");
    assertThat(one.brand()).isEqualTo("Samsung");
    assertThat(one.choices()).isEqualTo("Black, 128 GB, Matte");
    assertThat(one.options()).isEqualTo(Map.of("colour", "Black", "storage", "128 GB", "finish", "Matte"));
    assertThat(one.price()).isEqualTo(new Money(29_999_00));
    assertThat(one.mrp()).isEqualTo(new Money(34_999_00));
    assertThat(one.discountPercent()).isEqualTo(14);
    assertThat(one.picture()).isNotNull();
    assertThat(one.picture().alt()).isEqualTo("Galaxy A56, the box");
    assertThat(one.picture().files()).isNotEmpty();
    assertThat(versions.get(3).choices()).as("one version, no choices").isEmpty();
    assertThat(catalog.versions(List.of())).isEmpty();
  }

  @Test
  void theFirstPictureThatShowsAChoiceOfTheVersion() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BK", 29_999_00, Map.of(colour, "Black"))));
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BL", 31_999_00, Map.of(colour, "Blue"))));
    var blue = shown(shelf.picture(), "Galaxy A56 in blue");
    blue.putAll(Map.of("field", colour, "value", "Blue"));
    done(shelf.illustrate(a56, shown(shelf.picture(), "Galaxy A56, the box"), blue));
    done(admin.post(shelf.change(a56, "/publish"), Map.of()));

    List<CatalogVersion> versions = catalog.versions(List.of(versionOf(a56, 0), versionOf(a56, 1)));

    assertThat(versions).extracting(version -> version.picture().alt())
        .containsExactly("Galaxy A56, the box", "Galaxy A56 in blue");
  }

  @Test
  void aHundredVersionsTakeAsManyQueriesAsOne() {
    String id = shelf.publishedProduct("Clear Case", shelf.category("Covers"), samsung);
    Shelf.copy(database, "Clear Case", 99);
    List<SkuId> all =
        database.queryForList("SELECT id FROM catalog.skus", UUID.class).stream().map(SkuId::new).toList();
    assertThat(all).hasSize(100);
    List<SkuId> one = List.of(versionOf(id, 0));

    var queries = new ArrayList<List<Long>>();
    for (List<SkuId> asked : List.of(one, all)) {
      queries.add(
          List.of(
              statements.causedBy(() -> assertThat(catalog.versions(asked)).hasSize(asked.size()), "catalog"),
              statements.causedBy(() -> catalog.versions(asked), "media")));
    }

    assertThat(queries).containsOnly(List.of(2L, 1L));
    var tooMany = new ArrayList<>(all);
    tooMany.add(new SkuId(UUID.randomUUID()));
    assertThatThrownBy(() -> catalog.versions(tooMany)).isInstanceOf(IllegalArgumentException.class);
  }

  /** So a card can add its product to a cart when there is nothing to choose, and only then. */
  @Test
  void aCardNamesItsVersionWhenExactlyOneFits() {
    String single = shelf.product(form("Galaxy M15", phones, samsung));
    done(admin.post(shelf.change(single, "/skus"), sku("M15", 12_999_00, Map.of(colour, "Black"))));
    done(shelf.illustrate(single, shown(shelf.picture(), "Galaxy M15, the box")));
    done(admin.post(shelf.change(single, "/publish"), Map.of()));
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BK", 29_999_00, Map.of(colour, "Black"))));
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BL", 31_999_00, Map.of(colour, "Blue"))));
    done(shelf.illustrate(a56, shown(shelf.picture(), "Galaxy A56, the box")));
    done(admin.post(shelf.change(a56, "/publish"), Map.of()));

    Map<String, JsonNode> all = cards("/api/v1/categories/phones/products");
    Map<String, JsonNode> blueOnes = cards("/api/v1/categories/phones/products?spec=colour:Blue");

    assertThat(all.get("samsung-galaxy-m15").required("onlyVersion").asString()).isEqualTo(versionOf(single, 0).value().toString());
    assertThat(all.get("samsung-galaxy-a56").required("onlyVersion").isNull()).as("two fit").isTrue();
    assertThat(blueOnes.get("samsung-galaxy-a56").required("onlyVersion").asString())
        .as("one of them fits")
        .isEqualTo(versionOf(a56, 1).value().toString());
  }

  private Map<String, JsonNode> cards(String address) {
    var answer = new Browser(port).get(address);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    var cards = new java.util.HashMap<String, JsonNode>();
    JSON.readTree(answer.body()).required("items").forEach(card -> cards.put(card.required("slug").asString(), card));
    return cards;
  }

  private SkuId versionOf(String product, int place) {
    return new SkuId(UUID.fromString(shelf.skuOf(product, place)));
  }
}
