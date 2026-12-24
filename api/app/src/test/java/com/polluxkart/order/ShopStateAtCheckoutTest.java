package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.quote;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Which GST an order carries follows the state in the tax settings (#154): from the next quote on, and never for an
 * order that was placed. The ids are those of docs/design/test/issue-154-store-tax-settings.md.
 */
@IntegrationTest
class ShopStateAtCheckoutTest {

  /** Pincodes that no other test uses: 430000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(430_000);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Browser admin;
  private Browser shopper;
  private String phone;
  private String lucknow;
  private String bengaluru;

  @BeforeEach
  void aShopInUttarPradeshAndAShopperWithTwoAddresses() {
    asANewShopHasIt();
    admin = people.admin(port).browser();
    var store = new Store(admin, database);
    phone = store.phone("Galaxy A56").getFirst();
    store.receive(phone, 20);
    shopper = people.shopper(port).browser();
    int first = NEXT.getAndAdd(10);
    directory.importDirectory(
        Areas.file(
            first + ",LUCKNOW,UTTAR PRADESH,26.85,80.95", (first + 1) + ",BENGALURU,KARNATAKA,12.97,77.59"));
    areas.add(
        new UserId(UUID.randomUUID()),
        Areas.inDays("Our part of India", Areas.states(IndianState.UTTAR_PRADESH, IndianState.KARNATAKA), 2, 4, false),
        AreaPlace.FIRST);
    lucknow = address(shopper, "UTTAR_PRADESH", String.valueOf(first));
    bengaluru = address(shopper, "KARNATAKA", String.valueOf(first + 1));
    add(shopper, phone, 1);
  }

  @AfterEach
  void asANewShopHasIt() {
    TaxSettingsPage.asANewShopHasThem(database);
    Areas.asANewShopHasThem(database);
  }

  /** Q1: one phone of Rs 29,999 holds 18/118 of it as GST, Rs 4,576.12. A new shop is in Uttar Pradesh, before an admin has typed anything in. */
  @Test
  void theNextQuoteFollowsTheStateOfTheSettings() {
    assertThat(taxOf(quote(shopper, lucknow, "ONLINE"))).containsExactly(228_806L, 228_806L, 0L);
    assertThat(taxOf(quote(shopper, bengaluru, "ONLINE"))).containsExactly(0L, 0L, 457_612L);

    TaxSettingsPage.moveToKarnataka(admin);

    assertThat(taxOf(quote(shopper, lucknow, "ONLINE"))).containsExactly(0L, 0L, 457_612L);
    assertThat(taxOf(quote(shopper, bengaluru, "ONLINE"))).containsExactly(228_806L, 228_806L, 0L);
  }

  /** Q2: the taxes of an order are those of the moment when it was placed, whatever the settings say later. */
  @Test
  void anOrderThatWasPlacedKeepsItsTaxes() {
    String before = order(lucknow);
    Map<String, Object> asPlaced = row(before);
    List<Map<String, Object>> lines = lines(before);

    TaxSettingsPage.moveToKarnataka(admin);
    add(shopper, phone, 1);
    String after = order(lucknow);

    assertThat(asPlaced)
        .containsEntry("shop_state", "UTTAR_PRADESH")
        .containsEntry("supply", "WITHIN_STATE")
        .containsEntry("cgst_paise", 228_806L)
        .containsEntry("igst_paise", 0L);
    assertThat(row(before)).isEqualTo(asPlaced);
    assertThat(lines(before)).isEqualTo(lines);
    assertThat(row(after))
        .containsEntry("shop_state", "KARNATAKA")
        .containsEntry("supply", "BETWEEN_STATES")
        .containsEntry("cgst_paise", 0L)
        .containsEntry("igst_paise", 457_612L);
  }

  /** CGST, SGST and IGST of the whole order, in paise. */
  private static List<Long> taxOf(JsonNode quote) {
    return List.of(
        quote.required("cgstPaise").asLong(),
        quote.required("sgstPaise").asLong(),
        quote.required("igstPaise").asLong());
  }

  private String order(String address) {
    long total = quote(shopper, address, "ONLINE").required("totalPaise").asLong();
    return placed(place(shopper, UUID.randomUUID().toString(), address, "ONLINE", total)).required("number").asString();
  }

  private Map<String, Object> row(String number) {
    return database.queryForMap("SELECT * FROM orders.orders WHERE number = ?", number);
  }

  private List<Map<String, Object>> lines(String number) {
    return database.queryForList(
        "SELECT * FROM orders.order_items WHERE order_id = ? ORDER BY position", idOf(database, number));
  }
}
