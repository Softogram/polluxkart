package com.polluxkart.catalog;

import static com.polluxkart.Browser.atOnce;
import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** How an admin gives a product its pictures, after they are uploaded. */
@IntegrationTest
class ProductPicturesTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  private Shelf shelf;
  private String phones;
  private String colour;
  private String product;

  @BeforeEach
  void aPhoneInTwoColours() {
    Shelf.empty(database);
    admin = people.admin(port);
    browser = admin.browser();
    shelf = new Shelf(browser);
    phones = shelf.category("Phones");
    colour = shelf.field(phones, "CHOICE", "Colour", colours("Black", "Blue"));
    product = shelf.product(form("Galaxy A56", phones, shelf.brand("Samsung")));
  }

  @Test
  void theyComeBackInTheirOrder() {
    String front = shelf.picture();
    String blue = shelf.picture();

    done(shelf.illustrate(product, shown(front, " Galaxy  A56 "), shownFor("Blue", blue)));

    JsonNode pictures = shelf.read(product).required("pictures");
    assertThat(pictures).hasSize(2);
    JsonNode first = pictures.get(0);
    assertThat(first.required("picture").asString()).isEqualTo(front);
    assertThat(first.required("alt").asString()).isEqualTo("Galaxy A56");
    assertThat(first.required("field").isNull()).isTrue();
    assertThat(first.required("files")).hasSize(3);
    assertThat(first.required("files").get(2).required("width").asInt()).isEqualTo(640);
    JsonNode second = pictures.get(1);
    assertThat(second.required("field").asString()).isEqualTo(colour);
    assertThat(second.required("value").asString()).isEqualTo("Blue");
    assertThat(second.required("files")).isNotEqualTo(first.required("files"));

    done(shelf.illustrate(product, shownFor("Blue", blue), shown(front, "Galaxy A56")));
    assertThat(ids()).containsExactly(blue, front);
    done(shelf.illustrate(product, shown(front, "Galaxy A56")));
    assertThat(ids()).containsExactly(front);
  }

  @Test
  void eachProductHasItsOwn() {
    String other = shelf.product(form("Galaxy A36", phones, shelf.brand("Samsung India")));
    String picture = shelf.picture();
    done(shelf.illustrate(other, shown(picture, "Galaxy A36")));

    done(shelf.illustrate(product, shown(picture, "Galaxy A56")));

    assertThat(shelf.read(other).required("pictures").get(0).required("alt").asString())
        .isEqualTo("Galaxy A36");
    assertThat(shelf.read(product).required("pictures").get(0).required("alt").asString())
        .isEqualTo("Galaxy A56");
  }

  @Test
  void whatCannotBeShownIsRefused() {
    String picture = shelf.picture();
    String chip = shelf.field(phones, "CHOICE", "Chip", Map.of("choices", List.of("Exynos")));
    String ofCables =
        shelf.field(shelf.category("Cables"), "CHOICE", "Colour", colours("Black", "Blue"));
    var good = shown(picture, "Galaxy A56");
    var unknown = shown("00000000-0000-7000-8000-000000000000", "Galaxy A56");

    assertWrong(shelf.illustrate(product, good, unknown));
    assertWrong(shelf.illustrate(product, good, shown(picture, "The same one again")));
    for (Map<String, Object> choice :
        List.<Map<String, Object>>of(
            Map.of("field", colour, "value", "Red"),
            Map.of("field", colour),
            Map.of("value", "Blue"),
            Map.of("field", chip, "value", "Exynos"),
            Map.of("field", ofCables, "value", "Blue"))) {
      var wrong = new HashMap<>(good);
      wrong.putAll(choice);
      assertWrong(shelf.illustrate(product, wrong));
    }
    assertThat(ids()).isEmpty();
  }

  @Test
  void eachNeedsATextForThoseWhoCannotSeeIt() {
    String picture = shelf.picture();

    assertRefusedAt("items[0].alt", "required", shown(picture, " "));
    assertRefusedAt("items[0].alt", "invalid_length", shown(picture, "a".repeat(201)));
    done(shelf.illustrate(product, shown(picture, "a".repeat(200))));
  }

  @Test
  void aProductHasAtMostTwelve() {
    List<Map<String, Object>> thirteen =
        IntStream.range(0, 13).mapToObj(number -> shown(shelf.picture(), "No. " + number)).toList();
    String address = shelf.change(product, "/pictures");

    assertThat(browser.put(address, Map.of("items", thirteen)).code())
        .isEqualTo("validation_failed");
    done(browser.put(address, Map.of("items", thirteen.subList(0, 12))));
    assertThat(ids()).hasSize(12);
  }

  @Test
  void aChoiceStaysWhileAPictureHasIt() {
    done(shelf.illustrate(product, shownFor("Blue", shelf.picture())));

    assertThat(browser.put(changeOfColour(), colourForm("Black")).code())
        .isEqualTo("spec_field_in_use");
    assertThat(browser.delete(Shelf.CATEGORIES + "/" + phones + "/fields/" + colour).code())
        .isEqualTo("spec_field_in_use");
    done(browser.put(changeOfColour(), colourForm("Blue")));
  }

  @Test
  void aChoiceDoesNotGoWhileAPictureGetsIt() throws Exception {
    Browser other = people.admin(port).browser();
    var blue = Map.of("items", List.of(shownFor("Blue", shelf.picture())));
    for (int round = 0; round < 10; round++) {
      String pictures = shelf.change(product, "/pictures");
      String field = changeOfColour();

      List<Answer> answers =
          atOnce(
              () -> browser.put(field, colourForm("Black")), () -> other.put(pictures, blue));

      assertThat(answers.stream().map(Answer::status).toList())
          .as("either the choice is gone, or the picture has it")
          .isIn(List.of(204, 400), List.of(409, 204));
      done(shelf.illustrate(product));
      done(browser.put(changeOfColour(), colourForm("Black", "Blue")));
    }
  }

  @Test
  void theAuditLogSaysWhatWasShown() {
    String front = shelf.picture();
    String blue = shelf.picture();
    done(shelf.illustrate(product, shown(front, "Front"), shownFor("Blue", blue)));
    done(shelf.illustrate(product, shown(front, "Front"), shownFor("Blue", blue)));
    done(shelf.illustrate(product));

    String both = "%s Front; %s In blue (Colour: Blue)".formatted(front, blue);
    assertThat(AuditLog.of(database, admin, product, 3).subList(1, 3))
        .containsExactly(
            "PRODUCT_CHANGED PICTURES null->" + both, "PRODUCT_CHANGED PICTURES " + both + "->null");
  }

  private Map<String, Object> shownFor(String choice, String picture) {
    var shown = shown(picture, "In " + choice.toLowerCase(Locale.ROOT));
    shown.putAll(Map.of("field", colour, "value", choice));
    return shown;
  }

  private List<String> ids() {
    return shelf
        .read(product)
        .required("pictures")
        .valueStream()
        .map(picture -> picture.required("picture").asString())
        .toList();
  }

  private static void assertWrong(Answer answer) {
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("product_pictures_wrong");
  }

  private void assertRefusedAt(String field, String code, Map<String, Object> picture) {
    Answer answer = shelf.illustrate(product, picture);
    assertThat(answer.code()).isEqualTo("validation_failed");
    JsonNode error = new JsonMapper().readTree(answer.body()).required("errors").required(0);
    assertThat(error.required("field").asString()).isEqualTo(field);
    assertThat(error.required("code").asString()).isEqualTo(code);
  }

  private static Map<String, Object> colours(String... choices) {
    return Map.of("choices", List.of(choices), "variant", true);
  }

  private static Map<String, Object> colourForm(String... choices) {
    var form = new HashMap<String, Object>(colours(choices));
    form.putAll(Map.of("kind", "CHOICE", "label", "Colour", "group", "General"));
    form.putAll(Map.of("filterable", false, "comparable", false));
    return form;
  }

  private String changeOfColour() {
    String category = Shelf.CATEGORIES + "/" + phones;
    JsonNode field =
        new JsonMapper().readTree(browser.get(category).body()).required("fields").required(0);
    return category + "/fields/" + colour + "?version=" + field.required("version");
  }
}
