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
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.ProductId;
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

/** What other services, such as the wishlist of the cart, learn about whole products (#129). */
@IntegrationTest
class CatalogProductsTest {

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
            phones, "CHOICE", "Colour", Map.of("variant", true, "choices", List.of("Black", "Blue", "Green")));
  }

  @Test
  void eachKnownProductOnceInTheOrderAskedWithItsLowestPrice() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    // The cheaper one comes second, and its MRP is another, so the price and the MRP must come from one version.
    done(admin.post(shelf.change(a56, "/skus"), sku("A56-BK", 31_999_00, Map.of(colour, "Black"))));
    var green = sku("A56-GR", 27_999_00, Map.of(colour, "Green"));
    green.put("mrpPaise", 29_999_00);
    done(admin.post(shelf.change(a56, "/skus"), green));
    var off = sku("A56-BL", 19_999_00, Map.of(colour, "Blue"));
    off.put("active", false);
    done(admin.post(shelf.change(a56, "/skus"), off));
    done(shelf.illustrate(a56, shown(shelf.picture(), "Galaxy A56, the box"), shown(shelf.picture(), "Its back")));
    done(admin.post(shelf.change(a56, "/publish"), Map.of()));
    String m15 = shelf.publishedProduct("Galaxy M15", shelf.category("Covers"), samsung);
    String draft = shelf.product(form("Galaxy A99", phones, samsung));
    done(admin.post(shelf.change(draft, "/skus"), sku("A99", 10_000_00, Map.of(colour, "Black"))));
    String archived = shelf.publishedProduct("Galaxy A17", shelf.category("Old phones"), samsung);
    done(admin.post(shelf.change(archived, "/archive"), Map.of()));
    ProductId unknown = new ProductId(UUID.randomUUID());

    List<CatalogProduct> products =
        catalog.products(List.of(id(m15), unknown, id(a56), id(draft), id(m15), id(archived)));

    assertThat(products).extracting(CatalogProduct::id).containsExactly(id(m15), id(a56), id(draft), id(archived));
    assertThat(products).extracting(CatalogProduct::onSale).containsExactly(true, true, false, false);
    CatalogProduct phone = products.get(1);
    assertThat(phone.slug()).isEqualTo("samsung-galaxy-a56");
    assertThat(phone.name()).isEqualTo("Galaxy A56");
    assertThat(phone.brand()).isEqualTo("Samsung");
    assertThat(phone.price()).as("the switched-off one is cheaper, and not sold").isEqualTo(new Money(27_999_00));
    assertThat(phone.mrp()).as("of the green one").isEqualTo(new Money(29_999_00));
    assertThat(phone.discountPercent()).isEqualTo(6);
    assertThat(phone.severalPrices()).isTrue();
    assertThat(phone.onlyVersion()).isNull();
    assertThat(phone.picture()).isNotNull();
    assertThat(phone.picture().alt()).isEqualTo("Galaxy A56, the box");
    assertThat(phone.picture().files()).isNotEmpty();
    CatalogProduct cover = products.getFirst();
    assertThat(cover.onlyVersion()).isEqualTo(new SkuId(UUID.fromString(shelf.skuOf(m15, 0))));
    assertThat(cover.severalPrices()).isFalse();
    for (CatalogProduct notSold : products.subList(2, 4)) {
      assertThat(notSold.price()).as(notSold.name()).isNull();
      assertThat(notSold.mrp()).as(notSold.name()).isNull();
      assertThat(notSold.discountPercent()).as(notSold.name()).isZero();
      assertThat(notSold.severalPrices()).as(notSold.name()).isFalse();
      assertThat(notSold.onlyVersion()).as("an archived product still has a version switched on").isNull();
    }
    assertThat(products.get(3).picture()).as("a product that was on sale had a picture").isNotNull();
    assertThat(products.get(2).picture()).as("a draft has none yet").isNull();
    assertThat(catalog.products(List.of())).isEmpty();
  }

  @Test
  void aHundredProductsTakeAsManyQueriesAsOne() {
    String id = shelf.publishedProduct("Clear Case", shelf.category("Covers"), samsung);
    Shelf.copy(database, "Clear Case", 99);
    List<ProductId> all =
        database.queryForList("SELECT id FROM catalog.products", UUID.class).stream().map(ProductId::new).toList();
    assertThat(all).hasSize(100);
    List<ProductId> one = List.of(id(id));

    var queries = new ArrayList<List<Long>>();
    for (List<ProductId> asked : List.of(one, all)) {
      queries.add(
          List.of(
              statements.causedBy(() -> assertThat(catalog.products(asked)).hasSize(asked.size()), "catalog"),
              statements.causedBy(() -> catalog.products(asked), "media")));
    }

    assertThat(queries).containsOnly(List.of(1L, 1L));
    var tooMany = new ArrayList<>(all);
    tooMany.add(new ProductId(UUID.randomUUID()));
    assertThatThrownBy(() -> catalog.products(tooMany)).isInstanceOf(IllegalArgumentException.class);
  }

  /** So a heart knows what to save, on the page of a product and on its card. */
  @Test
  void thePageAndTheCardOfAProductNameIt() {
    String id = shelf.publishedProduct("Galaxy M15", shelf.category("Covers"), samsung);

    JsonNode page = JSON.readTree(new Browser(port).get("/api/v1/products/samsung-galaxy-m15").body());
    JsonNode card =
        JSON.readTree(new Browser(port).get("/api/v1/categories/covers/products").body()).required("items").get(0);

    assertThat(page.required("id").asString()).isEqualTo(id);
    assertThat(card.required("id").asString()).isEqualTo(id);
    assertThat(card.required("slug").asString()).isEqualTo("samsung-galaxy-m15");
  }

  private static ProductId id(String product) {
    return new ProductId(UUID.fromString(product));
  }
}
