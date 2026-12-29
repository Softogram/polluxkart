package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.order.Checkout;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cart when inventory does not answer (#127): it shows every line and every sum, and never claims anything about
 * stock. Inventory is the real one behind a door that a test can close, as a database that is down closes it.
 */
@IntegrationTest
@Import(CartWithoutInventoryTest.Door.class)
@ExtendWith(OutputCaptureExtension.class)
class CartWithoutInventoryTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final AtomicBoolean DOWN = new AtomicBoolean();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Store store;
  private Browser guest;
  private String black;
  private String blue;

  @BeforeEach
  void aCartOfTwoLines() {
    DOWN.set(false);
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    store.receive(black, 20);
    store.receive(blue, 1);
    guest = new Browser(port);
    assertThat(guest.post(ITEMS, Map.of("sku", black, "quantity", 2)).status()).isEqualTo(200);
    assertThat(guest.post(ITEMS, Map.of("sku", blue, "quantity", 3)).status()).isEqualTo(200);
  }

  @AfterEach
  void inventoryAnswersAgain() {
    DOWN.set(false);
  }

  @Test
  void theCartShowsWithoutAWordAboutStock(CapturedOutput output) {
    JsonNode before = read();
    assertThat(stockOf(before)).as("while inventory answers").containsExactly("SHORT_OF_STOCK", "IN_STOCK");

    DOWN.set(true);
    JsonNode cart = read();

    assertThat(stockOf(cart)).containsExactly("NOT_CHECKED", "NOT_CHECKED");
    assertThat(cart.required("units").asInt()).isEqualTo(5);
    assertThat(cart.required("subtotalPaise").asLong()).isEqualTo(2 * 29_999_00L + 3 * 31_999_00L);
    assertThat(withoutStock(cart)).as("everything else as before").isEqualTo(withoutStock(before));
    List<JsonNode> logged = Logs.withEvent(output, "cart_stock_not_checked");
    assertThat(logged).hasSize(1);
    assertThat(logged.getFirst().required("lines").asInt()).isEqualTo(2);
  }

  @Test
  void aChangeOfTheCartAnswersToo() {
    DOWN.set(true);

    Answer fewer = guest.patch(ITEMS + "/" + blue, Map.of("quantity", 1));

    assertThat(fewer.status()).as(fewer.body()).isEqualTo(200);
    assertThat(stockOf(JSON.readTree(fewer.body()))).containsExactly("NOT_CHECKED", "NOT_CHECKED");
  }

  /** Nothing goes into a cart that nobody could check (#125). */
  @Test
  void anAddIsRefusedAndChangesNothing() {
    DOWN.set(true);

    Answer more = guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    Answer newCart = new Browser(port).post(ITEMS, Map.of("sku", black, "quantity", 1));

    assertThat(more.status()).as(more.body()).isEqualTo(503);
    assertThat(more.code()).isEqualTo("service_unavailable");
    assertThat(newCart.code()).isEqualTo("service_unavailable");
    assertThat(newCart.status()).isEqualTo(503);
    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts", Integer.class)).isEqualTo(1);
    assertThat(
            database.queryForObject(
                "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, black))
        .isEqualTo(2);
  }

  @Test
  void theStockIsBackAsSoonAsInventoryAnswers() {
    DOWN.set(true);
    assertThat(stockOf(read())).containsExactly("NOT_CHECKED", "NOT_CHECKED");

    DOWN.set(false);

    assertThat(stockOf(read())).containsExactly("SHORT_OF_STOCK", "IN_STOCK");
  }

  /** A cart with nothing on sale asks inventory nothing, so it never says that it could not ask. */
  @Test
  void aCartWithNothingOnSaleSaysNothingOfIt(CapturedOutput output) {
    store.archive(store.productOf(black, database));
    DOWN.set(true);

    JsonNode cart = read();

    assertThat(cart.required("lines").valueStream().map(line -> line.required("stock").isNull()))
        .containsExactly(true, true);
    assertThat(Logs.withEvent(output, "cart_stock_not_checked")).isEmpty();
  }

  /**
   * F1 of docs/design/test/issue-356-buy-again.md: "Buy again" while inventory does not answer puts nothing into the
   * cart, and says that the shop is not available just now.
   */
  @Test
  void buyingAgainWithoutInventoryPutsNothingIn() {
    Areas.asANewShopHasThem(database);
    try {
      directory.importDirectory(Areas.file("419000,LUCKNOW,UTTAR PRADESH,26.85,80.95"));
      areas.add(
          new UserId(UUID.randomUUID()),
          Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true),
          AreaPlace.FIRST);
      People.Person person = people.shopper(port);
      Browser shopper = person.browser();
      String home = Checkout.address(shopper, "UTTAR_PRADESH", "419000");
      Checkout.add(shopper, black, 2);
      long total = Checkout.totalOf(shopper, home, "ONLINE");
      String number =
          Checkout.placed(Checkout.place(shopper, UUID.randomUUID().toString(), home, "ONLINE", total))
              .required("number")
              .asString();
      Checkout.add(shopper, blue, 1);
      String before = cartRowsOf(person.id());
      DOWN.set(true);

      Answer answer = shopper.call("POST", "/api/v1/orders/" + number + "/buy-again");

      assertThat(answer.status()).as(answer.body()).isEqualTo(503);
      assertThat(answer.code()).isEqualTo("service_unavailable");
      assertThat(cartRowsOf(person.id())).isEqualTo(before).contains(blue).doesNotContain(black);
    } finally {
      Areas.asANewShopHasThem(database);
    }
  }

  /** The lines of the account's cart, with all they hold. */
  private String cartRowsOf(UUID account) {
    return database
        .queryForList(
            """
            SELECT row_to_json(item)::text FROM cart.cart_items item JOIN cart.carts cart ON cart.id = item.cart_id
             WHERE cart.user_id = ? ORDER BY item.sku_id
            """,
            String.class,
            account)
        .toString();
  }

  private JsonNode read() {
    Answer answer = guest.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<String> stockOf(JsonNode cart) {
    return cart.required("lines").valueStream().map(line -> line.required("stock").asString()).toList();
  }

  private static String withoutStock(JsonNode cart) {
    return cart.toString().replaceAll("\"stock\":\"[A-Z_]+\"", "");
  }

  /** The real inventory, unless the test closed the door, as when its database does not answer. */
  @TestConfiguration(proxyBeanMethods = false)
  static class Door {

    @Bean
    @Primary
    InventoryApi inventoryBehindADoor(@Qualifier("inventory") InventoryApi real) {
      return new InventoryApi() {
        @Override
        public DeliveryEstimate deliveryEstimate(Pincode pincode) {
          return real.deliveryEstimate(pincode);
        }

        @Override
        public List<Available> available(List<SkuId> skus) {
          if (DOWN.get()) {
            throw new DataAccessResourceFailureException("the database of inventory does not answer");
          }
          return real.available(skus);
        }

        @Override
        public Reservation reserve(ReserveStock command) {
          return real.reserve(command);
        }

        @Override
        public ReservationMove commit(ReservationId reservation) {
          return real.commit(reservation);
        }

        @Override
        public ReservationMove release(ReservationId reservation) {
          return real.release(reservation);
        }

        @Override
        public ReservationMove consume(ReservationId reservation) {
          return real.consume(reservation);
        }

        @Override
        public ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units) {
          return real.sendBack(reservation, units);
        }

        @Override
        public ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units) {
          return real.takeBack(reservation, units);
        }
      };
    }
  }
}
