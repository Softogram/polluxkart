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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** How an admin arranges what the shop sells. */
@IntegrationTest
class CategoriesTest {

  private static final String CATEGORIES = "/api/v1/admin/catalog/categories";
  private static final Map<String, Object> DISPLAY_SIZE =
      Map.of(
          "kind", "NUMBER",
          "label", "Display size",
          "group", "Display",
          "unit", "inches",
          "choices", List.of(),
          "filterable", true,
          "comparable", true,
          "variant", false);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;

  @BeforeEach
  void anEmptyShop() {
    Shelf.empty(database);
    admin = people.admin(port);
    browser = admin.browser();
  }

  @Test
  void aCategoryComesBackAsItWasEntered() {
    String id = add(Map.of("name", " Phones & Tablets ", "hsnCode", "8517 13", "gstRateBps", 1800));

    JsonNode category = read(id).path("category");
    assertThat(category.path("name").asString()).isEqualTo("Phones & Tablets");
    assertThat(category.path("slug").asString()).isEqualTo("phones-tablets");
    assertThat(category.path("hsnCode").asString()).isEqualTo("851713");
    assertThat(category.path("gstRateBps").asInt()).isEqualTo(1800);
    assertThat(category.path("parent").isNull()).isTrue();
  }

  @Test
  void anotherNameKeepsTheWebAddress() {
    String id = add(Map.of("name", "Phones"));

    assertThat(change(id, Map.of("name", "Mobile phones")).status()).isEqualTo(204);

    JsonNode category = read(id).path("category");
    assertThat(category.path("name").asString()).isEqualTo("Mobile phones");
    assertThat(category.path("slug").asString()).isEqualTo("phones");
  }

  /** Or the second admin would bring back what the first one has just changed, without seeing it. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    String phones = add(Map.of("name", "Phones"));
    String size = addField(phones, DISPLAY_SIZE);
    String oldCategory = newest(at(phones), read(phones).path("category"));
    String oldField = newest(field(phones, size), read(phones).path("fields").path(0));
    change(phones, Map.of("name", "Mobile phones"));
    changeField(phones, size, with(DISPLAY_SIZE, "label", "Screen"));

    for (Answer late :
        List.of(
            browser.put(oldCategory, Map.of("name", "Phones", "gstRateBps", 1800)),
            browser.put(oldField, with(DISPLAY_SIZE, "filterable", false)))) {
      assertThat(late.status()).isEqualTo(409);
      assertThat(late.code()).isEqualTo("concurrent_update");
    }

    assertThat(read(phones).path("category").path("name").asString()).isEqualTo("Mobile phones");
    assertThat(read(phones).path("category").path("gstRateBps").isNull()).isTrue();
    assertThat(fields(phones).getFirst())
        .containsEntry("label", "Screen")
        .containsEntry("filterable", true);
  }

  @Test
  void twoAdminsWithTheSameIdeaMakeOneCategory() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      var phones = Map.of("name", "Phones " + round);

      List<Answer> answers =
          atOnce(() -> browser.post(CATEGORIES, phones), () -> other.post(CATEGORIES, phones));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
    }
  }

  /** Each of the two waits for the other one then, and the database has to end it. */
  @Test
  void twoCategoriesCannotMoveIntoEachOther() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String one = add(Map.of("name", "One " + round));
      String two = add(Map.of("name", "Two " + round));

      List<Answer> answers =
          atOnce(
              () -> browser.put(at(one) + "?version=0", Map.of("name", "One", "parent", two)),
              () -> other.put(at(two) + "?version=0", Map.of("name", "Two", "parent", one)));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    }
  }

  /** Our code asks for all of this first. A mistake in it must not reach what shoppers see. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          categories_slug_uq             | categories (slug, name) VALUES ('phones', 'Other phones')
          categories_slug_form           | categories (slug, name) VALUES ('Smart phones', 'Phones')
          categories_name_length         | categories (slug, name) VALUES ('tv', '')
          categories_hsn_code_form       | categories (slug, name, hsn_code) VALUES ('tv', 'TV', '85171')
          categories_gst_rate_range      | categories (slug, name, gst_rate_bps) VALUES ('tv', 'TV', 4001)
          categories_two_levels          | categories (slug, name, parent_id) VALUES ('tv', 'TV', '{child}')
          categories_icon_known          | categories (slug, name, icon) VALUES ('tv', 'TV', 'TV')
          categories_look_only_at_the_top| categories (slug, name, parent_id, icon) VALUES ('tv', 'TV', '{top}', 'TELEVISION')
          categories_look_only_at_the_top| categories (slug, name, parent_id, picture_id) VALUES ('tv', 'TV', '{top}', uuidv7())
          spec_fields_category_id_fkey   | {field} VALUES (uuidv7(), 'b', 'B', 'G', 'TEXT', null, '{}', false, false, 2)
          spec_fields_key_uq             | {field} VALUES ('{top}', 'a', 'B', 'G', 'TEXT', null, '{}', false, false, 2)
          spec_fields_key_form           | {field} VALUES ('{top}', 'B!', 'B', 'G', 'TEXT', null, '{}', false, false, 2)
          spec_fields_label_length       | {field} VALUES ('{top}', 'b', '', 'G', 'TEXT', null, '{}', false, false, 2)
          spec_fields_group_length       | {field} VALUES ('{top}', 'b', 'B', '', 'TEXT', null, '{}', false, false, 2)
          spec_fields_kind_known         | {field} VALUES ('{top}', 'b', 'B', 'G', 'DATE', null, '{}', false, false, 2)
          spec_fields_unit_length        | {field} VALUES ('{top}', 'b', 'B', 'G', 'NUMBER', '', '{}', false, false, 2)
          spec_fields_unit_of_a_number   | {field} VALUES ('{top}', 'b', 'B', 'G', 'TEXT', 'GB', '{}', false, false, 2)
          spec_fields_choices_of_a_choice| {field} VALUES ('{top}', 'b', 'B', 'G', 'CHOICE', null, '{}', false, false, 2)
          spec_fields_choices_of_a_choice| {field} VALUES ('{top}', 'b', 'B', 'G', 'NUMBER', null, '{1}', false, false, 2)
          spec_fields_choices_number     | {field} VALUES ('{top}', 'b', 'B', 'G', 'CHOICE', null, array_fill('a'::text, ARRAY[51]), false, false, 2)
          spec_fields_choices_not_empty  | {field} VALUES ('{top}', 'b', 'B', 'G', 'CHOICE', null, '{a,""}', false, false, 2)
          spec_fields_filter_not_by_text | {field} VALUES ('{top}', 'b', 'B', 'G', 'TEXT', null, '{}', true, false, 2)
          spec_fields_variant_is_a_choice| {field} VALUES ('{top}', 'b', 'B', 'G', 'NUMBER', null, '{}', false, true, 2)
          spec_fields_position_uq        | {field} VALUES ('{top}', 'b', 'B', 'G', 'TEXT', null, '{}', false, false, 1)
          """)
  void theDatabaseRefusesWhatOurCodeMustNotSend(String rule, String row) {
    String top = add(Map.of("name", "Phones"));
    String child = add(Map.of("name", "Covers", "parent", top));
    addField(top, with(DISPLAY_SIZE, "label", "A"));
    String sql =
        row.replace("{top}", top)
            .replace("{child}", child)
            .replace(
                "{field}",
                "spec_fields (category_id, key, label, group_name, kind, unit, choices, filterable,"
                    + " is_variant, position, comparable)")
            .replaceFirst("\\)$", row.startsWith("{field}") ? ", false)" : ")");

    assertThatThrownBy(() -> database.update("INSERT INTO catalog." + sql))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  @Test
  void twoCategoriesCannotShareAWebAddress() {
    add(Map.of("name", "Phones"));

    Answer answer = browser.post(CATEGORIES, Map.of("name", "phones!"));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("category_exists");
  }

  @Test
  void aNameWithoutLettersGivesNoWebAddress() {
    assertThat(browser.post(CATEGORIES, Map.of("name", "फ़ोन")).code())
        .isEqualTo("name_without_letters");
  }

  @ParameterizedTest
  @CsvSource({
    "name,       ' ',   required",
    "hsnCode,    85171, invalid_format",
    "hsnCode,    85,    invalid_format",
    "gstRateBps, -1,    out_of_range",
    "gstRateBps, 4001,  out_of_range"
  })
  void aWrongFieldIsNamed(String field, String value, String code) {
    var form = new HashMap<String, Object>(Map.of("name", "Phones"));
    form.put(field, field.equals("gstRateBps") ? Integer.valueOf(value) : value);

    Answer answer = browser.post(CATEGORIES, form);

    assertThat(answer.status()).isEqualTo(400);
    JsonNode error = new JsonMapper().readTree(answer.body()).path("errors").path(0);
    assertThat(error.path("field").asString()).isEqualTo(field);
    assertThat(error.path("code").asString()).isEqualTo(code);
  }

  @Test
  void aCategoryInsideAnotherHoldsNoMore() {
    String accessories = add(Map.of("name", "Accessories"));
    String chargers = add(Map.of("name", "Chargers", "parent", accessories));
    String phones = add(Map.of("name", "Phones"));

    assertTooDeep(browser.post(CATEGORIES, Map.of("name", "Cables", "parent", chargers)));
    assertTooDeep(change(accessories, Map.of("name", "Accessories", "parent", phones)));
    assertTooDeep(change(phones, Map.of("name", "Phones", "parent", phones)));
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE catalog.categories SET parent_id = ?::uuid WHERE id = ?::uuid",
                    phones,
                    accessories))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(change(chargers, Map.of("name", "Chargers", "parent", phones)).status())
        .isEqualTo(204);
  }

  @Test
  void aParentThatDoesNotExistIsRefused() {
    var form = Map.of("name", "Chargers", "parent", "00000000-0000-0000-0000-000000000000");

    assertThat(browser.post(CATEGORIES, form).code()).isEqualTo("category_not_found");
  }

  @Test
  void onlyAnEmptyCategoryCanBeDeleted() {
    String accessories = add(Map.of("name", "Accessories"));
    String chargers = add(Map.of("name", "Chargers", "parent", accessories));
    addField(chargers, DISPLAY_SIZE);

    assertThat(browser.delete(at(accessories)).code()).isEqualTo("category_in_use");
    assertThat(browser.delete(at(chargers)).status()).isEqualTo(204);
    assertThat(browser.delete(at(accessories)).status()).isEqualTo(204);
    assertThat(browser.delete(at(accessories)).code()).isEqualTo("category_not_found");
  }

  @Test
  void aSpecificationComesBackAsItWasEntered() {
    String phones = add(Map.of("name", "Phones"));

    String id = addField(phones, DISPLAY_SIZE);

    var expected = new HashMap<>(DISPLAY_SIZE);
    expected.put("id", id);
    expected.put("version", 0);
    expected.put("key", "display-size");
    assertThat(fields(phones)).containsExactly(expected);
  }

  @Test
  void anEmptyLineIsNoChoice() {
    String phones = add(Map.of("name", "Phones"));

    addField(phones, colour("Midnight  black", " ", "", "Blue "));

    assertThat(fields(phones).getFirst())
        .containsEntry("choices", List.of("Midnight black", "Blue"));
  }

  @Test
  void whatDoesNotFitTheKindIsRefused() {
    String phones = add(Map.of("name", "Phones"));

    assertContradiction(phones, colour());
    assertContradiction(phones, colour("Black", "Black"));
    assertContradiction(phones, with(colour("Black"), "unit", "GB"));
    assertContradiction(phones, with(DISPLAY_SIZE, "choices", List.of("6.1")));
    assertContradiction(phones, with(DISPLAY_SIZE, "variant", true));
    assertContradiction(
        phones, with(with(DISPLAY_SIZE, "kind", "TEXT"), "unit", null)); // a filter by a text
    assertThat(fields(phones)).isEmpty();
  }

  @Test
  void theKindOfASpecificationStays() {
    String phones = add(Map.of("name", "Phones"));
    String size = addField(phones, DISPLAY_SIZE);

    var other = with(with(with(DISPLAY_SIZE, "kind", "YES_NO"), "unit", null), "label", "Big");
    assertThat(changeField(phones, size, other).code()).isEqualTo("spec_field_contradiction");

    assertThat(changeField(phones, size, with(DISPLAY_SIZE, "label", "Screen")).status())
        .isEqualTo(204);
    assertThat(fields(phones).getFirst())
        .containsEntry("label", "Screen")
        .containsEntry("key", "display-size");
  }

  @Test
  void aCategoryHasEachSpecificationOnce() {
    String phones = add(Map.of("name", "Phones"));
    String laptops = add(Map.of("name", "Laptops"));
    addField(phones, DISPLAY_SIZE);
    addField(laptops, DISPLAY_SIZE);

    Answer answer =
        browser.post(at(phones) + "/fields", with(DISPLAY_SIZE, "label", "display SIZE"));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("spec_field_exists");
  }

  @Test
  void aSpecificationMovesUp() {
    String phones = add(Map.of("name", "Phones"));
    addField(phones, with(DISPLAY_SIZE, "label", "A"));
    String b = addField(phones, with(DISPLAY_SIZE, "label", "B"));
    String c = addField(phones, with(DISPLAY_SIZE, "label", "C"));
    browser.delete(field(phones, b));
    String d = addField(phones, with(DISPLAY_SIZE, "label", "D"));

    moveUp(phones, c);
    assertThat(labels(phones)).containsExactly("C", "A", "D");
    moveUp(phones, c);
    assertThat(labels(phones)).containsExactly("C", "A", "D");
    moveUp(phones, d);
    assertThat(labels(phones)).containsExactly("C", "D", "A");
  }

  @Test
  void aSpecificationIsReachedOnlyThroughItsCategory() {
    String phones = add(Map.of("name", "Phones"));
    String laptops = add(Map.of("name", "Laptops"));
    String size = addField(phones, DISPLAY_SIZE);

    assertThat(browser.put(field(laptops, size) + "?version=0", DISPLAY_SIZE).code())
        .isEqualTo("spec_field_not_found");
    assertThat(browser.delete(field(laptops, size)).code()).isEqualTo("spec_field_not_found");
    assertThat(browser.post(field(laptops, size) + "/move-up", Map.of()).code())
        .isEqualTo("spec_field_not_found");
    assertThat(fields(phones)).hasSize(1);
  }

  @Test
  void everyChangeIsInTheAuditLog() {
    String phones = add(Map.of("name", "Phones", "gstRateBps", 1800));
    change(phones, Map.of("name", "Mobile phones", "gstRateBps", 1800));
    // Nothing is different afterwards, so nothing is written down.
    assertThat(change(phones, Map.of("name", "Mobile phones", "gstRateBps", 1800)).status())
        .isEqualTo(204);
    String size = addField(phones, DISPLAY_SIZE);
    changeField(phones, size, with(DISPLAY_SIZE, "filterable", false));
    assertThat(changeField(phones, size, with(DISPLAY_SIZE, "filterable", false)).status())
        .isEqualTo(204);
    browser.delete(field(phones, size));
    browser.delete(at(phones));

    assertThat(AuditLog.of(database, admin, phones, 3))
        .containsExactly(
            "CATEGORY_ADDED CATEGORY_NAME null->Phones, GST_RATE null->1800",
            "CATEGORY_CHANGED CATEGORY_NAME Phones->Mobile phones",
            "CATEGORY_DELETED CATEGORY_NAME Mobile phones->null, GST_RATE 1800->null");
    assertThat(AuditLog.of(database, admin, size, 3).get(1))
        .isEqualTo("SPEC_FIELD_CHANGED SPEC_FILTERABLE true->false");
  }

  /** T3 of docs/design/test/issue-436-category-picture.md: without an icon or a picture, it answers with neither. */
  @Test
  void everybodySeesTheCategoriesInOrder() {
    String phones = add(Map.of("name", "phones"));
    String tablets = add(Map.of("name", "Tablets"));
    String covers = add(Map.of("name", "Covers", "parent", phones));
    String chargers = add(Map.of("name", "Chargers", "parent", phones));
    var shelf = new Shelf(browser);
    String acme = shelf.brand("Acme");
    for (String category : List.of(tablets, covers, chargers)) {
      shelf.publishedProduct("Product " + category.substring(24), category, acme);
    }

    Answer answer = new Browser(port).get("/api/v1/categories");

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body())
        .isEqualTo(
            """
            {"items":[{"slug":"phones","name":"phones","icon":null,"picture":null,"products":2,"inside":[\
            {"slug":"chargers","name":"Chargers","products":1},{"slug":"covers","name":"Covers","products":1}]},\
            {"slug":"tablets","name":"Tablets","icon":null,"picture":null,"products":1,"inside":[]}]}""");
  }

  private static Map<String, Object> colour(String... choices) {
    return Map.of(
        "kind", "CHOICE",
        "label", "Colour",
        "group", "Body",
        "choices", List.of(choices),
        "filterable", true,
        "comparable", false,
        "variant", true);
  }

  private static Map<String, Object> with(Map<String, Object> form, String field, Object value) {
    var changed = new HashMap<>(form);
    changed.put(field, value);
    return changed;
  }

  private String add(Map<String, ?> form) {
    return idIn(browser.post(CATEGORIES, form));
  }

  private String addField(String category, Map<String, ?> form) {
    return idIn(browser.post(at(category) + "/fields", form));
  }

  private static String idIn(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return new JsonMapper().readTree(answer.body()).required("id").asString();
  }

  /** As the page does, which shows the newest version. */
  private Answer change(String id, Map<String, ?> form) {
    return browser.put(newest(at(id), read(id).path("category")), form);
  }

  private Answer changeField(String category, String id, Map<String, ?> form) {
    JsonNode found =
        StreamSupport.stream(read(category).path("fields").spliterator(), false)
            .filter(field -> field.path("id").asString().equals(id))
            .findFirst()
            .orElseThrow();
    return browser.put(newest(field(category, id), found), form);
  }

  private static String newest(String address, JsonNode found) {
    return address + "?version=" + found.required("version").asLong();
  }

  private void moveUp(String category, String id) {
    assertThat(browser.post(field(category, id) + "/move-up", Map.of()).status()).isEqualTo(204);
  }

  private JsonNode read(String id) {
    return new JsonMapper().readTree(browser.get(at(id)).body());
  }

  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> fields(String category) {
    return StreamSupport.stream(read(category).required("fields").spliterator(), false)
        .map(field -> (Map<String, Object>) new JsonMapper().convertValue(field, Map.class))
        .toList();
  }

  private List<Object> labels(String category) {
    return fields(category).stream().map(field -> field.get("label")).toList();
  }

  private static void assertTooDeep(Answer answer) {
    assertThat(answer.code()).isEqualTo("category_too_deep");
  }

  private void assertContradiction(String category, Map<String, ?> form) {
    assertThat(browser.post(at(category) + "/fields", form).code())
        .as("%s", form)
        .isEqualTo("spec_field_contradiction");
  }

  private static String at(String category) {
    return CATEGORIES + "/" + category;
  }

  private static String field(String category, String id) {
    return at(category) + "/fields/" + id;
  }
}
