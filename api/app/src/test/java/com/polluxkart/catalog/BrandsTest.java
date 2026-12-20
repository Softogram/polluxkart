package com.polluxkart.catalog;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** How an admin keeps the list of brands. */
@IntegrationTest
class BrandsTest {

  private static final String BRANDS = "/api/v1/admin/catalog/brands";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  private Shelf shelf;

  @BeforeEach
  void anEmptyShop() {
    Shelf.empty(database);
    admin = people.admin(port);
    browser = admin.browser();
    shelf = new Shelf(browser);
  }

  @Test
  void everybodySeesTheBrandsInOrder() {
    String phones = shelf.category("Phones");
    for (String name : List.of("realme", "OnePlus", " boAt ")) {
      shelf.publishedProduct("Phone " + name.strip(), phones, add(name));
    }

    Answer answer = new Browser(port).get("/api/v1/brands");

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body())
        .isEqualTo(
            """
            {"items":[{"slug":"boat","name":"boAt"},{"slug":"oneplus","name":"OnePlus"},\
            {"slug":"realme","name":"realme"}]}""");
  }

  @Test
  void oneBrandIsFoundByItsWebAddress() {
    shelf.publishedProduct("Nord", shelf.category("Phones"), add("OnePlus"));

    assertThat(new Browser(port).get("/api/v1/brands/oneplus").body())
        .isEqualTo("{\"slug\":\"oneplus\",\"name\":\"OnePlus\"}");
    Answer missing = new Browser(port).get("/api/v1/brands/acme");
    assertThat(missing.status()).isEqualTo(404);
    assertThat(missing.code()).isEqualTo("brand_not_found");
  }

  @Test
  void anotherNameKeepsTheWebAddress() {
    String id = add("OnePlus");
    String other = add("Samsung");

    assertThat(rename(id, "OnePlus India").status()).isEqualTo(204);

    assertThat(read(id).path("name").asString()).isEqualTo("OnePlus India");
    assertThat(read(id).path("slug").asString()).isEqualTo("oneplus");
    assertThat(rename(id, "OnePlus Nord").status()).as("a second time").isEqualTo(204);
    assertThat(read(other).path("name").asString()).isEqualTo("Samsung");
  }

  @Test
  void theSameBrandInOtherLettersIsRefused() {
    add("OnePlus");

    assertExists(browser.post(BRANDS, Map.of("name", "ONEPLUS")));
  }

  /** The web address stays when the name changes, so it cannot find two brands with one name. */
  @Test
  void aBrandCannotGetTheNameOfAnother() {
    String onePlus = add("OnePlus");
    String samsung = add("Samsung");

    assertExists(rename(samsung, "ONEPLUS"));
    assertThat(read(samsung).path("name").asString()).isEqualTo("Samsung");

    assertThat(rename(onePlus, "One+ India").status()).isEqualTo(204);
    assertExists(browser.post(BRANDS, Map.of("name", "ONE+ INDIA"))); // its name
    assertExists(browser.post(BRANDS, Map.of("name", "OnePlus"))); // its web address
    assertThat(rename(samsung, "ONEPLUS").status()).isEqualTo(204);
  }

  @Test
  void aBrandCanGetItsOwnNameInOtherLetters() {
    String id = add("Boat");

    assertThat(rename(id, "boAt").status()).isEqualTo(204);

    assertThat(read(id).path("name").asString()).isEqualTo("boAt");
  }

  /** Or the second admin would bring back the old name, without seeing that it had changed. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    String id = add("OnePlus");
    String old = newest(id);
    rename(id, "OnePlus India");

    Answer late = browser.put(old, Map.of("name", "One Plus"));

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    assertThat(read(id).path("name").asString()).isEqualTo("OnePlus India");
  }

  @Test
  void twoAdminsWithTheSameIdeaMakeOneBrand() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      var acme = Map.of("name", "Acme " + round);

      List<Answer> answers =
          atOnce(() -> browser.post(BRANDS, acme), () -> other.post(BRANDS, acme));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
    }
  }

  @Test
  void twoAdminsCannotRenameABrandAtTheSameMoment() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String acme = newest(add("Acme " + round));
      var one = Map.of("name", "One " + round);
      var two = Map.of("name", "Two " + round);

      List<Answer> answers = atOnce(() -> browser.put(acme, one), () -> other.put(acme, two));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
      assertThat(answers)
          .extracting(Answer::code)
          .containsExactlyInAnyOrder(null, "concurrent_update");
    }
  }

  @Test
  void twoBrandsCannotGetOneNameAtTheSameMoment() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String one = newest(add("One " + round));
      String two = newest(add("Two " + round));
      var acme = Map.of("name", "Acme " + round);

      List<Answer> answers = atOnce(() -> browser.put(one, acme), () -> other.put(two, acme));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
      assertThat(answers).extracting(Answer::code).containsExactlyInAnyOrder(null, "brand_exists");
    }
  }

  /** Our code asks for all of this first. A mistake in it must not reach what shoppers see. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          brands_slug_uq     | 'oneplus',   'Another one'
          brands_name_uq     | 'another-1', 'ONEPLUS'
          brands_slug_form   | 'One Plus',  'Another one'
          brands_name_length | 'another-1', ''
          brands_name_length | 'another-1', repeat('a', 61)
          """,
      quoteCharacter = '"')
  void theDatabaseRefusesWhatOurCodeMustNotSend(String rule, String row) {
    add("OnePlus");

    assertThatThrownBy(
            () ->
                database.update("INSERT INTO catalog.brands (slug, name) VALUES (" + row + ")"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  @Test
  void aBrandNeedsAName() {
    String id = add("OnePlus");
    for (String name : List.of(" ", "a".repeat(61))) {
      for (Answer answer :
          List.of(browser.post(BRANDS, Map.of("name", name)), rename(id, name))) {
        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.code()).isEqualTo("validation_failed");
        JsonNode error = new JsonMapper().readTree(answer.body()).path("errors").path(0);
        assertThat(error.path("field").asString()).isEqualTo("name");
      }
    }
    assertThat(browser.post(BRANDS, Map.of("name", "a".repeat(60))).status()).isEqualTo(201);
  }

  @Test
  void aNameWithoutLettersGivesNoWebAddress() {
    assertThat(browser.post(BRANDS, Map.of("name", "बोट")).code())
        .isEqualTo("name_without_letters");
  }

  @Test
  void aDeletedBrandIsGone() {
    String id = add("OnePlus");
    String address = newest(id);
    String other = add("Samsung");

    assertThat(browser.delete(BRANDS + "/" + id).status()).isEqualTo(204);

    assertThat(browser.delete(BRANDS + "/" + id).code()).isEqualTo("brand_not_found");
    assertThat(browser.put(address, Map.of("name", "One")).code()).isEqualTo("brand_not_found");
    assertThat(brands()).extracting(brand -> brand.path("id").asString()).containsExactly(other);
  }

  @Test
  void everyChangeIsInTheAuditLog() {
    String id = add("OnePlus");
    rename(id, "OnePlus India");
    // Nothing is different afterwards, so nothing is written down.
    assertThat(rename(id, "OnePlus India").status()).isEqualTo(204);
    browser.delete(BRANDS + "/" + id);

    assertThat(AuditLog.of(database, admin, id, 3))
        .containsExactly(
            "BRAND_ADDED BRAND_NAME null->OnePlus",
            "BRAND_RENAMED BRAND_NAME OnePlus->OnePlus India",
            "BRAND_DELETED BRAND_NAME OnePlus India->null");
  }

  private String add(String name) {
    Answer answer = browser.post(BRANDS, Map.of("name", name));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return new JsonMapper().readTree(answer.body()).required("id").asString();
  }

  /** As the page does, which shows the newest version. */
  private Answer rename(String id, String name) {
    return browser.put(newest(id), Map.of("name", name));
  }

  private String newest(String id) {
    return BRANDS + "/" + id + "?version=" + read(id).required("version").asLong();
  }

  private JsonNode read(String id) {
    return brands().stream()
        .filter(brand -> brand.path("id").asString().equals(id))
        .findFirst()
        .orElseThrow();
  }

  private List<JsonNode> brands() {
    JsonNode list = new JsonMapper().readTree(browser.get(BRANDS).body());
    return StreamSupport.stream(list.required("items").spliterator(), false).toList();
  }

  private static void assertExists(Answer answer) {
    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("brand_exists");
  }
}
