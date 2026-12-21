package com.polluxkart.identity.internal;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.GoogleStandIn;
import com.polluxkart.People;
import com.polluxkart.cart.Store;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The guest cart joins the account's cart after every way of signing in, because each one gives the browser a
 * session that the cart counts. The cart asks nothing of identity but who is signed in (#126).
 */
class SignInMergesTheCartTest extends IdentityIntegrationTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";

  @Autowired private People people;

  private String black;
  private Browser browser;

  @BeforeEach
  void aGuestWithTwoInTheCart() {
    var store = new Store(people.admin(port).browser(), database);
    black = store.phone("Galaxy A56").getFirst();
    store.receive(black, 20);
    browser = browser();
    Answer added = browser.post(ITEMS, Map.of("sku", black, "quantity", 2));
    assertThat(added.status()).as(added.body()).isEqualTo(200);
  }

  @Test
  void withEmailAndPassword() {
    UUID priya = addAccount(PRIYA);

    assertThat(signIn(browser, PRIYA, PASSWORD).status()).isEqualTo(204);

    assertMergedInto(priya);
  }

  @Test
  void withGoogle() {
    assertThat(browser.get("/api/v1/auth/google/start").status()).isEqualTo(302);
    URI back =
        GoogleStandIn.signIn(
            browser.pageOfLastAnswer(),
            "31769150350006150715113082367",
            Map.of("email", PRIYA, "email_verified", true));
    assertThat(browser.get(back.getRawPath() + "?" + back.getRawQuery()).status()).isEqualTo(302);
    assertThat(browser.pageOfLastAnswer()).isEqualTo("/");

    assertMergedInto(priya());
  }

  @Test
  void withANewAccountInTheSameBrowser() {
    Map<String, ?> form = Map.of("email", PRIYA, "password", PASSWORD, "acceptsTerms", true);
    assertThat(browser.post("/api/v1/auth/register", form).status()).isEqualTo(204);
    awaitListeners();
    String secret = INBOX.getFirst().secret();

    Answer confirmed =
        browser.post("/api/v1/auth/verify-email", Map.of("token", secret, "password", PASSWORD));

    assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(204);
    assertMergedInto(priya());
  }

  /** Beside the admin who filled the shop. */
  private UUID priya() {
    return database.queryForObject("SELECT id FROM identity.users WHERE email = ?", UUID.class, PRIYA);
  }

  private void assertMergedInto(UUID account) {
    Answer answer = browser.get(CART);

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode lines = JSON.readTree(answer.body()).required("lines");
    assertThat(lines).hasSize(1);
    assertThat(lines.get(0).required("sku").asString()).isEqualTo(black);
    assertThat(lines.get(0).required("quantity").asInt()).isEqualTo(2);
    assertThat(browser.cookiesOfLastAnswer())
        .anySatisfy(cookie -> assertThat(cookie).startsWith(COOKIE + "=;").contains("Max-Age=0"));
    assertThat(database.queryForList("SELECT user_id FROM cart.carts", UUID.class))
        .isEqualTo(List.of(account));
  }
}
