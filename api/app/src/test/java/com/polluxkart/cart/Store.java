package com.polluxkart.cart;

import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.catalog.Shelf;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** A shop with a phone in two colours and a cover, as an admin fills it, for the tests of the cart. */
public final class Store {

  public static final String CART = "/api/v1/cart";
  public static final String ITEMS = "/api/v1/cart/items";

  private final Browser admin;
  private final Shelf shelf;
  final String phones;
  final String samsung;
  final String colour;

  public Store(Browser admin, JdbcTemplate database) {
    this.admin = admin;
    Shelf.empty(database);
    database.update("DELETE FROM cart.carts");
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    colour =
        shelf.field(
            phones, "CHOICE", "Colour", Map.of("variant", true, "choices", List.of("Black", "Blue")));
  }

  Shelf shelf() {
    return shelf;
  }

  /**
   * On sale in black for 29,999 rupees and in blue for 31,999, with a picture of the box and one of the blue one.
   * Returns the ids of the black and the blue one.
   */
  public List<String> phone(String name) {
    String id = shelf.product(form(name, phones, samsung));
    String code = name.toUpperCase(java.util.Locale.ROOT).replace(' ', '-');
    done(admin.post(shelf.change(id, "/skus"), sku(code + "-BK", 29_999_00, Map.of(colour, "Black"))));
    done(admin.post(shelf.change(id, "/skus"), sku(code + "-BL", 31_999_00, Map.of(colour, "Blue"))));
    var blue = shown(shelf.picture(), name + " in blue");
    blue.putAll(Map.of("field", colour, "value", "Blue"));
    done(shelf.illustrate(id, shown(shelf.picture(), name + ", the box"), blue));
    done(admin.post(shelf.change(id, "/publish"), Map.of()));
    return List.of(shelf.skuOf(id, 0), shelf.skuOf(id, 1));
  }

  /** A product with one version and no choices, on sale. Returns the id of its version. */
  public String cover(String name) {
    String covers = shelf.category("Covers " + name);
    return shelf.skuOf(shelf.publishedProduct(name, covers, samsung), 0);
  }

  /** A version of a product that an admin has not put on sale yet. */
  String draft(String name) {
    String id = shelf.product(form(name, phones, samsung));
    done(admin.post(shelf.change(id, "/skus"), sku("DRAFT", 10_000_00, Map.of(colour, "Black"))));
    return shelf.skuOf(id, 0);
  }

  /** The product of a version. */
  public String productOf(String sku, JdbcTemplate database) {
    return database.queryForObject(
        "SELECT cast(product_id AS text) FROM catalog.skus WHERE id = ?::uuid", String.class, sku);
  }

  public void receive(String sku, int units) {
    Answer answer =
        admin.postOnce(
            "/api/v1/admin/inventory/stock/" + sku + "/receipts",
            UUID.randomUUID().toString(),
            Map.of("quantity", units));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
  }

  /** Units that went missing, as an admin writes them off. */
  public void lose(String sku, int units) {
    Answer answer =
        admin.postOnce(
            "/api/v1/admin/inventory/stock/" + sku + "/adjustments",
            UUID.randomUUID().toString(),
            Map.of("change", -units, "cause", "LOST"));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
  }

  /** As an order holds units, until orders exist (#133). */
  public static void hold(JdbcTemplate database, String sku, int units) {
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?::uuid, 'RESERVE', 0, ?, gen_random_uuid())
        """,
        sku,
        units);
  }

  public void archive(String product) {
    done(admin.post(shelf.change(product, "/archive"), Map.of()));
  }

  public void reprice(String product, String sku, String code, long pricePaise, String colourChoice) {
    done(
        admin.put(
            shelf.change(product, "/skus/" + sku),
            Shelf.sku(code, pricePaise, Map.of(colour, colourChoice))));
  }

  /** The same at a price that may stand above the usual MRP, which becomes that price too (#431). */
  public void repriceAtMrp(String product, String sku, String code, long pricePaise, String colourChoice) {
    var form = Shelf.sku(code, pricePaise, Map.of(colour, colourChoice));
    form.put("mrpPaise", pricePaise);
    done(admin.put(shelf.change(product, "/skus/" + sku), form));
  }

  /** Another name for a product in the phones, as an admin writes it. */
  public void rename(String product, String name) {
    done(admin.put(shelf.change(product, ""), form(name, phones, samsung)));
  }

  /** A new picture in place of those that the product had. */
  public void newPicture(String product, String alt) {
    done(shelf.illustrate(product, shown(shelf.picture(), alt)));
  }

  public void switchOff(String product, String sku, String code, long pricePaise, String colourChoice) {
    var form = Shelf.sku(code, pricePaise, Map.of(colour, colourChoice));
    form.put("active", false);
    done(admin.put(shelf.change(product, "/skus/" + sku), form));
  }
}
