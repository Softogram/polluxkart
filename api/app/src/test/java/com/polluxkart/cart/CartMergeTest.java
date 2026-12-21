package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.catalog.Shelf;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A guest cart that joins the cart of an account, on the first cart request after sign-in that carries both the
 * session and the guest cookie: what arrives, that it happens once, under replays and at the same moment, and that a
 * refusal changes nothing. A guest's browser signs in here by taking the shopper's session cookie, as a sign-in does.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class CartMergeTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private DataSource dataSource;

  private Store store;
  private String black;
  private String blue;
  private Person shopper;
  private Browser guest;

  @BeforeEach
  void aPhoneInStockAShopperAndAGuest() {
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    store.receive(black, 20);
    store.receive(blue, 20);
    shopper = people.shopper(port);
    guest = new Browser(port);
  }

  @Test
  void theGuestCartJoinsTheAccountsCartOnTheFirstRequestAfterSignIn(CapturedOutput output) {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
    added(guest, black, 2);
    added(guest, blue, 1);
    String token = guest.cookie(COOKIE);

    JsonNode cart = read(signsIn(guest));

    assertThat(linesOf(cart)).containsExactly(blue + " 1 null", black + " 5 5");
    assertThat(cart.required("units").asInt()).isEqualTo(6);
    assertThat(cart.required("leftOut").asInt()).isZero();
    assertThat(forgetting(guest))
        .startsWith(COOKIE + "=;")
        .contains("; Path=/", "; Max-Age=0", "; Secure", "; HttpOnly", "; SameSite=Lax")
        .doesNotContain("Domain");
    assertThat(guest.cookie(COOKIE)).isEmpty();
    assertThat(
            database.queryForList(
                "SELECT cast(user_id AS text) AS account, token_hash IS NULL AS tokenless FROM cart.carts"))
        .as("only the account's cart is left")
        .containsExactly(Map.of("account", shopper.id().toString(), "tokenless", true));
    assertThat(count("cart.cart_items")).isEqualTo(2);
    assertThat(linesOf(read(people.anotherDevice(shopper, port))))
        .as("on another device")
        .containsExactly(blue + " 1 null", black + " 5 5");

    List<JsonNode> merged = Logs.withEvent(output, "guest_cart_merged");
    assertThat(merged).hasSize(1);
    assertThat(merged.getFirst().required("lines").asInt()).isEqualTo(2);
    assertThat(merged.getFirst().required("leftOut").asInt()).isZero();
    Logs.assertNeverMention(output, token);
  }

  @Test
  void bothQuantitiesTogetherStopAtTen() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 5));
    added(guest, black, 7);

    assertThat(linesOf(read(signsIn(guest)))).containsExactly(black + " 10 12");
  }

  @Test
  void intoAnAccountWithoutACartTheLinesArriveAsTheyWere() {
    added(guest, black, 2);
    added(guest, blue, 3);
    List<Map<String, Object>> before = linesInTheDatabase();

    assertThat(linesOf(read(signsIn(guest)))).containsExactly(blue + " 3 null", black + " 2 null");

    assertThat(linesInTheDatabase()).isEqualTo(before);
    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts WHERE user_id = ?", Integer.class, shopper.id()))
        .isOne();
  }

  /** The guest cart is deleted where it merges, so whatever comes again finds nothing more to merge. */
  @Test
  void theSameRequestAndTheOldCookieAgainChangeNothing() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
    added(guest, black, 2);
    String token = guest.cookie(COOKIE);
    String merged = read(signsIn(guest)).toString();

    assertThat(read(guest).toString()).isEqualTo(merged);
    Browser copy = new Browser(port).with(shopper.browser().session()).withCookie(COOKIE, token);
    assertThat(read(copy).toString()).as("the old cookie sent again").isEqualTo(merged);
    assertThat(forgetting(copy)).as("and forgotten again").contains("; Max-Age=0");
    assertThat(read(copy.with("")).required("lines")).as("the old cookie of a guest").isEmpty();

    assertThat(quantityOf(black)).isEqualTo(5);
  }

  /** Two tabs, or the server and the browser: the second waits at the account's cart, and finds the guest cart gone. */
  @Test
  void twoReadsAtTheSameMomentMergeOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      database.update("DELETE FROM cart.carts");
      shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
      Browser tab = new Browser(port);
      added(tab, black, 2);
      signsIn(tab);
      Browser otherTab = new Browser(port).withCookiesOf(tab);

      List<Answer> answers = Browser.atOnce(() -> tab.get(CART), () -> otherTab.get(CART));

      assertThat(answers).extracting(Answer::status).containsOnly(200);
      assertThat(quantityOf(black)).as("round " + round).isEqualTo(5);
      assertThat(count("cart.carts")).isOne();
    }
  }

  @Test
  void aReadAndAnAddAtTheSameMomentMergeOnceAndAddOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      database.update("DELETE FROM cart.carts");
      shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
      Browser tab = new Browser(port);
      added(tab, black, 2);
      signsIn(tab);
      Browser otherTab = new Browser(port).withCookiesOf(tab);

      List<Answer> answers =
          Browser.atOnce(
              () -> tab.get(CART), () -> otherTab.post(ITEMS, Map.of("sku", blue, "quantity", 1)));

      assertThat(answers).extracting(Answer::status).containsOnly(200);
      assertThat(quantityOf(black)).as("round " + round).isEqualTo(5);
      assertThat(quantityOf(blue)).as("round " + round).isEqualTo(1);
      assertThat(count("cart.carts")).isOne();
    }
  }

  /** A guest add that left before the sign-in: it lands in the guest cart before the merge, or in a new one after. */
  @Test
  void aGuestAddAtTheSameMomentAsTheMergeLosesNothing() throws Exception {
    for (int round = 0; round < 5; round++) {
      database.update("DELETE FROM cart.carts");
      Browser tab = new Browser(port);
      added(tab, black, 2);
      Browser before = new Browser(port).withCookie(COOKIE, tab.cookie(COOKIE));
      signsIn(tab);

      List<Answer> answers =
          Browser.atOnce(() -> tab.get(CART), () -> before.post(ITEMS, Map.of("sku", blue, "quantity", 1)));

      assertThat(answers).extracting(Answer::status).containsOnly(200);
      assertThat(quantityOf(black)).as("round " + round).isEqualTo(2);
      assertThat(quantityOf(blue)).as("round " + round).isEqualTo(1);
    }
  }

  /**
   * A guest add that still holds its cart, with a new line not yet saved, when the merge comes. The merge waits for it
   * at the guest cart's row, and then moves that line too. Without the wait, the merge would copy the lines it sees,
   * then delete the cart with the new line in it. The add is played here by a transaction of the test, so the moment
   * is certain.
   */
  @Test
  void theMergeWaitsForAGuestAddThatHoldsTheGuestCart() throws Exception {
    added(guest, black, 2);
    UUID guestCart = database.queryForObject("SELECT id FROM cart.carts", UUID.class);
    signsIn(guest);
    Answer merged;
    try (Connection add = dataSource.getConnection()) {
      add.setAutoCommit(false);
      try (var hold = add.prepareStatement("SELECT id FROM cart.carts WHERE id = ? FOR UPDATE")) {
        hold.setObject(1, guestCart);
        hold.executeQuery().close();
      }
      try (var line =
          add.prepareStatement(
              "INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at) VALUES (?, ?, 1, now())")) {
        line.setObject(1, guestCart);
        line.setObject(2, UUID.fromString(blue));
        line.executeUpdate();
      }
      CompletableFuture<Answer> merge = CompletableFuture.supplyAsync(() -> guest.get(CART));
      untilSomebodyWaitsForALock();
      add.commit();
      merged = merge.get(20, TimeUnit.SECONDS);
    }

    assertThat(merged.status()).as(merged.body()).isEqualTo(200);
    assertThat(linesOf(read(shopper.browser())))
        .containsExactlyInAnyOrder(black + " 2 null", blue + " 1 null");
  }

  /** The account's first cart is made by both at once, and they meet at its row. */
  @Test
  void twoBrowsersWithCartsOfTheirOwnSignInToOneAccountAtTheSameMoment() throws Exception {
    for (int round = 0; round < 3; round++) {
      database.update("DELETE FROM cart.carts");
      Browser laptop = new Browser(port);
      Browser phone = new Browser(port);
      added(laptop, black, 2);
      added(phone, blue, 3);
      signsIn(laptop);
      signsIn(phone);

      List<Answer> answers = Browser.atOnce(() -> laptop.get(CART), () -> phone.get(CART));

      assertThat(answers).extracting(Answer::status).containsOnly(200);
      assertThat(linesOf(read(shopper.browser())))
          .as("round " + round)
          .containsExactlyInAnyOrder(black + " 2 null", blue + " 3 null");
      assertThat(count("cart.carts")).isOne();
    }
  }

  @Test
  void aLineThatCannotBeBoughtNowArrivesToo() {
    List<String> archived = store.phone("Galaxy A17");
    store.receive(archived.get(0), 1);
    List<String> heldForAnOrder = store.phone("Galaxy A27");
    store.receive(heldForAnOrder.get(0), 1);
    added(guest, archived.get(0), 1);
    added(guest, heldForAnOrder.get(0), 1);
    store.archive(store.productOf(archived.get(0), database));
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?::uuid, 'RESERVE', 0, 1, gen_random_uuid())
        """,
        heldForAnOrder.get(0));

    JsonNode cart = read(signsIn(guest));

    assertThat(linesOf(cart))
        .containsExactly(heldForAnOrder.get(0) + " 1 null", archived.get(0) + " 1 null");
    assertThat(cart.required("lines").get(1).required("onSale").asBoolean()).isFalse();
  }

  /** At known times, the account's lines and the guest's in turn, so that the newest fifty are of both carts. */
  @Test
  void fiftyVersionsAtMostStayTheNewestOnesAndTheCartSaysHowManyDidNot() {
    List<String> versions = sixtyVersions();
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 1));
    added(guest, blue, 1);
    UUID account = database.queryForObject("SELECT id FROM cart.carts WHERE user_id IS NOT NULL", UUID.class);
    UUID guestCart = database.queryForObject("SELECT id FROM cart.carts WHERE user_id IS NULL", UUID.class);
    database.update("DELETE FROM cart.cart_items");
    Instant start = Instant.now().minus(2, ChronoUnit.DAYS);
    for (int line = 0; line < 60; line++) {
      database.update(
          "INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at) VALUES (?, ?::uuid, 1, ?)",
          line % 2 == 0 ? account : guestCart,
          versions.get(line),
          Timestamp.from(start.plus(line, ChronoUnit.MINUTES)));
    }

    // The merge comes with the first request after sign-in, here one more of the newest version.
    store.receive(versions.get(59), 5);
    Answer added = signsIn(guest).post(ITEMS, Map.of("sku", versions.get(59), "quantity", 1));

    assertThat(added.status()).as(added.body()).isEqualTo(200);
    assertThat(JSON.readTree(added.body()).required("leftOut").asInt()).isEqualTo(10);
    JsonNode cart = read(guest);
    assertThat(cart.required("lines")).hasSize(50);
    assertThat(cart.required("leftOut").asInt()).as("until the next change").isEqualTo(10);
    assertThat(cart.required("lines").valueStream().map(line -> line.required("sku").asString()))
        .as("the newest first")
        .containsExactlyElementsOf(versions.subList(10, 60).reversed());
    assertThat(cart.required("lines").get(0).required("quantity").asInt()).isEqualTo(2);

    Answer changed = guest.patch(ITEMS + "/" + versions.get(59), Map.of("quantity", 2));
    assertThat(JSON.readTree(changed.body()).required("leftOut").asInt()).as("after a change").isZero();
  }

  /** The account's black is older than its blue, and the guest's black newer than both. */
  @Test
  void aLineThatBothHeldTakesTheNewerTimeAndItsPlace() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 1));
    shopper.browser().post(ITEMS, Map.of("sku", blue, "quantity", 1));
    added(guest, black, 1);

    assertThat(linesOf(read(signsIn(guest)))).containsExactly(black + " 2 2", blue + " 1 null");
  }

  @Test
  void theNoteOfALineStaysUntilTheShopperChangesThatLine() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
    shopper.browser().post(ITEMS, Map.of("sku", blue, "quantity", 1));
    added(guest, black, 2);
    added(guest, blue, 2);
    assertThat(linesOf(read(signsIn(guest)))).containsExactly(blue + " 3 3", black + " 5 5");

    assertThat(linesOf(JSON.readTree(guest.patch(ITEMS + "/" + black, Map.of("quantity", 4)).body())))
        .containsExactly(blue + " 3 3", black + " 4 null");
    assertThat(linesOf(JSON.readTree(guest.post(ITEMS, Map.of("sku", blue, "quantity", 1)).body())))
        .containsExactly(blue + " 4 null", black + " 4 null");
  }

  /** The merge and the change are one transaction, so the guest cart is still there to merge with the next request. */
  @Test
  void aRefusalRightAfterSignInChangesNothingAlsoNoMerge() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 5));
    added(guest, black, 4);

    Answer refused = signsIn(guest).post(ITEMS, Map.of("sku", black, "quantity", 3));

    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("quantity_limit");
    assertThat(guest.cookiesOfLastAnswer()).noneMatch(cookie -> cookie.startsWith(COOKIE));
    assertThat(count("cart.carts")).as("both carts").isEqualTo(2);
    assertThat(linesOf(read(shopper.browser()))).containsExactly(black + " 5 null");

    assertThat(linesOf(read(guest))).containsExactly(black + " 9 9");
  }

  /** As from a tab that was open before the sign-in: the change means the merged line. */
  @Test
  void aChangeOfALineThatOnlyTheGuestCartHeldWorksOnTheMergedCart() {
    added(guest, black, 1);
    added(guest, blue, 2);

    Answer changed = signsIn(guest).patch(ITEMS + "/" + blue, Map.of("quantity", 4));

    assertThat(changed.status()).as(changed.body()).isEqualTo(200);
    assertThat(linesOf(JSON.readTree(changed.body()))).containsExactly(blue + " 4 null", black + " 1 null");
    assertThat(forgetting(guest)).contains("; Max-Age=0");

    Browser another = new Browser(port);
    added(another, black, 1);
    database.update("DELETE FROM cart.carts WHERE user_id IS NOT NULL");

    Answer removed = signsIn(another).delete(ITEMS + "/" + black);

    assertThat(removed.status()).as(removed.body()).isEqualTo(200);
    assertThat(JSON.readTree(removed.body()).required("lines")).isEmpty();
    assertThat(read(another).required("lines")).as("it does not come back").isEmpty();
    assertThat(count("cart.cart_items")).isZero();
  }

  @Test
  void aGuestCartThatIsTooOldDoesNotMerge() {
    added(guest, black, 1);
    database.update("UPDATE cart.carts SET created_at = now() - interval '40 days', changed_at = now() - interval '30 days 1 minute'");

    JsonNode cart = read(signsIn(guest));

    assertThat(cart.required("lines")).isEmpty();
    assertThat(forgetting(guest)).contains("; Max-Age=0");
    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts WHERE user_id IS NOT NULL", Integer.class))
        .as("no cart for the account")
        .isZero();
  }

  @Test
  void aCookieWhoseCartIsGoneMakesNoCartAndIsForgotten() {
    Answer answer = signsIn(guest.withCookie(COOKIE, "M".repeat(43))).get(CART);

    assertThat(answer.body()).isEqualTo("{\"lines\":[],\"units\":0,\"subtotalPaise\":0,\"leftOut\":0}");
    assertThat(forgetting(guest)).contains("; Max-Age=0");
    assertThat(count("cart.carts")).isZero();
  }

  /** A guest add that was already on its way when the shopper signed in. */
  @Test
  void aGuestCartMadeAfterTheMergeMergesWithTheNextRequest() {
    added(guest, black, 1);
    String token = guest.cookie(COOKIE);
    read(new Browser(port).withCookie(COOKIE, token).with(shopper.browser().session()));

    Browser late = new Browser(port).withCookie(COOKIE, token);
    added(late, blue, 1);
    assertThat(late.cookie(COOKIE)).as("a new token").isNotEqualTo(token);

    assertThat(linesOf(read(late.with(shopper.browser().session()))))
        .containsExactly(blue + " 1 null", black + " 1 null");
    assertThat(count("cart.carts")).isOne();
  }

  /** Until the code, an admin is a guest for the cart, as everywhere else. */
  @Test
  void anAdminWhoHasNotEnteredTheCodeIsAGuestUntilTheyDo() {
    Person admin = people.adminWithoutCode(port);

    Answer added = admin.browser().post(ITEMS, Map.of("sku", black, "quantity", 2));

    assertThat(added.status()).as(added.body()).isEqualTo(200);
    assertThat(admin.browser().cookie(COOKIE)).hasSize(43);
    assertThat(database.queryForObject("SELECT user_id IS NULL FROM cart.carts", Boolean.class)).isTrue();
    assertThat(read(admin.browser()).required("lines")).hasSize(1);
    assertThat(count("cart.carts")).isOne();

    Browser withCode = people.withCode(admin, port).withCookie(COOKIE, admin.browser().cookie(COOKIE));
    assertThat(linesOf(read(withCode))).containsExactly(black + " 2 null");
    assertThat(database.queryForObject("SELECT user_id FROM cart.carts", UUID.class)).isEqualTo(admin.id());
  }

  /** The account's cart is not copied back into the browser, which may be a shared one. */
  @Test
  void afterSignOutTheBrowserHasNoCart() {
    added(guest, black, 1);
    read(signsIn(guest));

    JsonNode signedOut = read(guest.with(""));

    assertThat(signedOut.required("lines")).isEmpty();
    assertThat(linesOf(read(shopper.browser()))).containsExactly(black + " 1 null");
  }

  @Test
  void aMergeOfThirtyLinesTakesAsManyStatementsAsOneOfOne() {
    List<String> versions = sixtyVersions();
    added(guest, black, 1);
    long one = statements.causedBy(() -> read(signsIn(guest)), "cart");

    database.update("DELETE FROM cart.carts");
    Browser full = new Browser(port);
    added(full, black, 1);
    database.update(
        """
        INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at)
        SELECT (SELECT id FROM cart.carts), cast(sku AS uuid), 1, now() FROM unnest(cast(? AS text[])) AS sku
        """,
        (Object) versions.subList(0, 29).toArray(String[]::new));
    long thirty = statements.causedBy(() -> read(signsIn(full)), "cart");

    assertThat(read(full).required("lines")).hasSize(30);
    assertThat(thirty).isEqualTo(one);
  }

  /** The database itself holds the rules, so no later mistake in the code can break them. */
  @Test
  void theDatabaseKeepsOneOwnerForEachCartAndNotesThatMakeSense() {
    Timestamp now = Timestamp.from(Instant.now());
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO cart.carts (user_id, token_hash, created_at, changed_at) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(),
                    new byte[32],
                    now,
                    now))
        .as("an account and a token")
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("carts_have_one_owner");
    assertThatThrownBy(
            () -> database.update("INSERT INTO cart.carts (created_at, changed_at) VALUES (?, ?)", now, now))
        .as("neither")
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("carts_have_one_owner");
    assertThat(
            database.update(
                "INSERT INTO cart.carts (user_id, created_at, changed_at) VALUES (?, ?, ?)", shopper.id(), now, now))
        .isOne();
    UUID account = database.queryForObject("SELECT id FROM cart.carts", UUID.class);
    assertThatThrownBy(() -> database.update("UPDATE cart.carts SET left_out = 0"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("carts_left_out_range");
    String line =
        "INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at, merged_quantity) VALUES (?, ?::uuid, 1, ?, ?)";
    for (int merged : new int[] {1, 21}) {
      assertThatThrownBy(() -> database.update(line, account, black, now, merged))
          .as(merged + " together")
          .isInstanceOf(DataIntegrityViolationException.class)
          .hasMessageContaining("cart_items_merged_quantity_range");
    }
    assertThat(database.update(line, account, black, now, 2)).isOne();
    assertThat(database.update(line, account, blue, now, 20)).isOne();
  }

  private void untilSomebodyWaitsForALock() throws InterruptedException {
    String waiting =
        "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()";
    for (int tries = 0; tries < 200; tries++) {
      if (database.queryForObject(waiting, Integer.class) > 0) {
        return;
      }
      Thread.sleep(25);
    }
    throw new AssertionError("the merge never waited");
  }

  /** The browser of a guest signs in to the shopper's account, as a sign-in sets the session cookie. */
  private Browser signsIn(Browser browser) {
    return browser.with(shopper.browser().session());
  }

  private static void added(Browser browser, String sku, int quantity) {
    Answer answer = browser.post(ITEMS, Map.of("sku", sku, "quantity", quantity));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  /** "sku quantity mergedQuantity" for each line, the newest first. */
  private static List<String> linesOf(JsonNode cart) {
    var lines = new ArrayList<String>();
    for (JsonNode line : cart.required("lines")) {
      JsonNode merged = line.required("mergedQuantity");
      lines.add(
          line.required("sku").asString()
              + " "
              + line.required("quantity").asInt()
              + " "
              + (merged.isNull() ? "null" : merged.asInt()));
    }
    return lines;
  }

  /** 60 versions on sale, the copies of one product. */
  private List<String> sixtyVersions() {
    store.cover("Clear Case");
    Shelf.copy(database, "Clear Case", 59);
    List<String> versions =
        database.queryForList(
            """
            SELECT cast(sku.id AS text) FROM catalog.skus sku
              JOIN catalog.products product ON product.id = sku.product_id
             WHERE product.name LIKE 'Clear Case%'
             ORDER BY sku.id
            """,
            String.class);
    assertThat(versions).hasSize(60);
    return versions;
  }

  private List<Map<String, Object>> linesInTheDatabase() {
    return database.queryForList(
        "SELECT sku_id, quantity, added_at, merged_quantity FROM cart.cart_items ORDER BY sku_id");
  }

  private JsonNode read(Browser browser) {
    Answer answer = browser.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static String forgetting(Browser browser) {
    return browser.cookiesOfLastAnswer().stream()
        .filter(cookie -> cookie.startsWith(COOKIE + "="))
        .findFirst()
        .orElseThrow(() -> new AssertionError("the cookie of the cart is not forgotten"));
  }

  private int quantityOf(String sku) {
    return database.queryForObject(
        "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  private int count(String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }
}
