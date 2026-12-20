package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What a shopper tells us about themselves: their name, and where they want their orders. */
class AddressBookTest extends IdentityIntegrationTest {

  private static final String ADDRESSES = "/api/v1/me/addresses";
  private static final String RAHUL = "rahul@example.com";
  private static final Map<String, Object> HOME =
      Map.of(
          "name", "Priya Sharma",
          "phone", "9876543210",
          "line1", "Flat 4B, Lotus Apartments",
          "line2", "Baner Road",
          "landmark", "Next to the post office",
          "city", "Pune",
          "state", "MAHARASHTRA",
          "pincode", "411045");

  @Autowired private ShoppersApi shoppers;

  private UserId priya;
  private Browser browser;

  @BeforeEach
  void priyaIsSignedIn() {
    priya = new UserId(addAccount(PRIYA));
    browser = signedIn(PRIYA);
  }

  @AfterEach
  void noAddressIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, "9876543210", "Lotus Apartments", "Priya Sharma", "411045");
  }

  @Test
  void anAddressComesBackAsItWasEntered() {
    String id = add(browser, HOME);

    JsonNode saved = listOf(browser).getFirst();
    var expected = new HashMap<>(HOME);
    expected.put("id", id);
    assertThat(new JsonMapper().convertValue(saved, Map.class)).isEqualTo(expected);
  }

  @Test
  void whatIsNotNeededMayBeMissing() {
    add(browser, with("line2", "  ", "landmark", null));

    JsonNode saved = listOf(browser).getFirst();
    assertThat(saved.path("line2").isNull()).isTrue();
    assertThat(saved.path("landmark").isNull()).isTrue();
  }

  @ParameterizedTest
  @CsvSource({
    "phone,   +91 98765 43210,        9876543210",
    "phone,   098765-43210,           9876543210",
    "phone,   919876543210,           9876543210",
    "pincode, 411 045,                411045",
    "city,    '  New\\n Delhi\\0 ', New Delhi",
    "name,    '\\240Priya\\tSharma',  Priya Sharma",
    // Two signs of Malayalam, which need the invisible one between them.
    "name,    'ന്\u200dറ',           'ന്\u200dറ'"
  })
  void whatPeopleTypeIsTidied(String field, String typed, String stored) {
    add(browser, with(field, typed.translateEscapes()));

    assertThat(listOf(browser).getFirst().path(field).asString())
        .isEqualTo(stored.translateEscapes());
  }

  @ParameterizedTest
  @CsvSource({
    "name,    ' ',           required",
    "name,    '\\240',       required",
    "phone,   ,              required",
    "phone,   5876543210,    invalid_format",
    "phone,   98765432101,   invalid_format",
    "phone,   020 25501000,  invalid_format",
    "line1,   '',            required",
    "city,    '\\0',         required",
    "state,   ,              required",
    "pincode, 011045,        invalid_format",
    "pincode, 41104,         invalid_format",
    "pincode, 4110455,       invalid_format",
  })
  void aWrongFieldIsNamed(String field, String value, String code) {
    Answer answer =
        browser.post(ADDRESSES, with(field, value == null ? null : value.translateEscapes()));

    assertRefused(answer, field, code);
  }

  @ParameterizedTest
  @CsvSource({"name, 100", "line1, 100", "line2, 100", "landmark, 100", "city, 50"})
  void aTextHasAnEnd(String field, int longest) {
    add(browser, with(field, "ä".repeat(longest)));

    assertRefused(
        browser.post(ADDRESSES, with(field, "a".repeat(longest + 1))), field, "invalid_length");
  }

  @Test
  void aStateThatDoesNotExistIsRefused() {
    assertThat(browser.post(ADDRESSES, with("state", "BOMBAY")).status()).isEqualTo(400);
    assertThat(listOf(browser)).isEmpty();
  }

  @Test
  void anAddressIsChangedAsAWhole() {
    String home = add(browser, HOME);
    String office = add(browser, with("city", "Mumbai"));

    var moved = with("city", "Nashik", "pincode", "422001", "landmark", null);
    assertThat(browser.put(ADDRESSES + "/" + home, moved).status()).isEqualTo(204);

    assertThat(ids(browser)).containsExactly(home, office);
    JsonNode saved = listOf(browser).getFirst();
    assertThat(saved.path("city").asString()).isEqualTo("Nashik");
    assertThat(saved.path("pincode").asString()).isEqualTo("422001");
    assertThat(saved.path("landmark").isNull()).isTrue();
    assertThat(listOf(browser).get(1).path("city").asString()).isEqualTo("Mumbai");
  }

  @Test
  void thereIsAlwaysOneDefaultAndItIsTheFirst() {
    String first = add(browser, HOME);
    String second = add(browser, HOME);
    String third = add(browser, HOME);
    assertThat(ids(browser)).as("nobody has chosen").containsExactly(first, second, third);

    makeDefault(second);
    assertThat(ids(browser)).containsExactly(second, first, third);
    makeDefault(third);
    assertThat(ids(browser)).containsExactly(third, second, first);

    assertThat(browser.delete(ADDRESSES + "/" + third).status()).isEqualTo(204);
    assertThat(ids(browser)).as("the one chosen before").containsExactly(second, first);
  }

  @Test
  void twentyAreEnough() {
    for (int i = 0; i < AddressBook.AT_MOST; i++) {
      add(browser, HOME);
    }

    Answer answer = browser.post(ADDRESSES, HOME);

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("too_many_addresses");
    assertThat(listOf(browser)).hasSize(AddressBook.AT_MOST);
    // Somebody else's do not count.
    addAccount(RAHUL);
    add(signedIn(RAHUL), HOME);
  }

  /** The answer is the same as for an id that does not exist, so nobody learns that it does. */
  @Test
  void nobodyReachesTheAddressOfSomebodyElse() {
    String home = add(browser, HOME);
    addAccount(RAHUL);
    Browser rahul = signedIn(RAHUL);
    Map<String, Object> before = database.queryForMap("SELECT * FROM identity.addresses");

    assertThat(listOf(rahul)).isEmpty();
    for (String id : List.of(home, UUID.randomUUID().toString())) {
      String address = ADDRESSES + "/" + id;
      for (Answer answer :
          List.of(
              rahul.put(address, with("city", "Mumbai")),
              rahul.post(address + "/default", Map.of()),
              rahul.delete(address))) {
        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.code()).isEqualTo("address_not_found");
      }
    }
    assertThat(database.queryForMap("SELECT * FROM identity.addresses")).isEqualTo(before);
  }

  @Test
  void otherServicesGetACopy() {
    UUID home = UUID.fromString(add(browser, HOME));
    UserId rahul = new UserId(addAccount(RAHUL));

    assertThat(shoppers.addressOf(priya, home))
        .isEqualTo(
            new DeliveryAddress(
                "Priya Sharma",
                "9876543210",
                "Flat 4B, Lotus Apartments",
                "Baner Road",
                "Next to the post office",
                "Pune",
                IndianState.MAHARASHTRA,
                "411045"));
    assertThat(shoppers.addressOf(rahul, home)).isNull();
    assertThat(shoppers.contactOf(priya)).isEqualTo(new Contact(new EmailAddress(PRIYA), null));
  }

  @Test
  void aShopperSaysWhatTheyWantToBeCalled() {
    var rahul = new UserId(addAccount(RAHUL));
    assertThat(name()).isNull();

    rename("  Priya   Sharma ");
    assertThat(name()).isEqualTo("Priya Sharma");
    assertThat(shoppers.contactOf(priya).name()).isEqualTo("Priya Sharma");
    assertThat(shoppers.contactOf(rahul).name()).isNull();

    assertRefused(browser.put("/api/v1/me/name", Map.of("name", "a".repeat(101))), "name", "invalid_length");
    assertThat(name()).isEqualTo("Priya Sharma");

    rename("");
    assertThat(name()).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"name", "addresses"})
  void whatTheyToldUsGoesWithTheAccount(String what) {
    add(browser, HOME);
    rename("Priya Sharma");

    database.update("DELETE FROM identity.users");

    assertThat(
            database.queryForObject(
                what.equals("name")
                    ? "SELECT count(*) FROM identity.users WHERE name IS NOT NULL"
                    : "SELECT count(*) FROM identity.addresses",
                Integer.class))
        .isZero();
  }

  private static Map<String, Object> with(Object... changes) {
    var address = new HashMap<>(HOME);
    for (int i = 0; i < changes.length; i += 2) {
      address.put((String) changes[i], changes[i + 1]);
    }
    return address;
  }

  private static String add(Browser browser, Map<String, Object> address) {
    Answer answer = browser.post(ADDRESSES, address);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    // So that no two of them are from the same moment.
    CLOCK.advance(Duration.ofSeconds(1));
    return new JsonMapper().readTree(answer.body()).path("id").asString();
  }

  private void makeDefault(String id) {
    assertThat(browser.post(ADDRESSES + "/" + id + "/default", Map.of()).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofSeconds(1));
  }

  private static List<JsonNode> listOf(Browser browser) {
    return new JsonMapper()
        .readTree(browser.get(ADDRESSES).body())
        .path("items")
        .valueStream()
        .toList();
  }

  private static List<String> ids(Browser browser) {
    return listOf(browser).stream().map(address -> address.path("id").asString()).toList();
  }

  private void rename(String name) {
    assertThat(browser.put("/api/v1/me/name", Map.of("name", name)).status()).isEqualTo(204);
  }

  private String name() {
    JsonNode name = new JsonMapper().readTree(browser.get("/api/v1/me").body()).path("name");
    return name.isNull() ? null : name.asString();
  }

  private static void assertRefused(Answer answer, String field, String code) {
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body())
        .contains("{\"field\":\"%s\",\"code\":\"%s\"}".formatted(field, code));
  }
}
