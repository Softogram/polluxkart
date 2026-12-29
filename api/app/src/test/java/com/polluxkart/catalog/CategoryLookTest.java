package com.polluxkart.catalog;

import static com.polluxkart.Browser.atOnce;
import static com.polluxkart.catalog.Shelf.CATEGORIES;
import static com.polluxkart.catalog.Shelf.done;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.HashMap;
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

/**
 * A category's icon and picture, for the tiles of the front page, and how many products are on sale in it. The rows
 * are those of docs/design/test/issue-436-category-picture.md.
 */
@IntegrationTest
class CategoryLookTest {

  private static final JsonMapper JSON = new JsonMapper();

  /** The same list as the database's check of categories_icon_known, and CategoryIcon's. */
  private static final List<String> ICONS =
      List.of(
          "PHONE", "TABLET", "LAPTOP", "COMPUTER", "HEADPHONES", "SPEAKER", "TELEVISION", "CAMERA",
          "GAMING", "SMARTWATCH", "CHARGER", "POWER_BANK", "CABLE", "STORAGE", "NETWORKING", "PRINTER",
          "KEYBOARD", "SMART_HOME", "SECURITY_CAMERA", "KITCHEN", "REFRIGERATOR", "WASHING_MACHINE",
          "AIR_CONDITIONER", "FAN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Person admin;
  private Browser browser;
  private Shelf shelf;
  private String phones;

  @BeforeEach
  void anEmptyShop() {
    Shelf.empty(database);
    admin = people.admin(port);
    browser = admin.browser();
    shelf = new Shelf(browser);
    phones = shelf.category("Phones");
  }

  /** I1. */
  @Test
  void aCategoryGetsAnIconAndAPicture() {
    String picture = shelf.picture();

    done(saveLook(phones, "PHONE", picture));

    JsonNode read = read(phones);
    assertThat(read.at("/category/version").asLong()).isEqualTo(1);
    assertThat(read.at("/look/icon").asString()).isEqualTo("PHONE");
    assertThat(read.at("/look/picture/id").asString()).isEqualTo(picture);
    JsonNode files = read.at("/look/picture/files");
    assertThat(files.size()).isEqualTo(3);
    assertThat(files.get(0).path("width").asInt()).isLessThan(files.get(2).path("width").asInt());
  }

  /** I2, I3. */
  @Test
  void eachPartChangesAloneAndAnotherCategoryKeepsItsOwn() {
    String tablets = shelf.category("Tablets");
    String ofTablets = shelf.picture();
    done(saveLook(tablets, "TABLET", ofTablets));
    String first = shelf.picture();
    String second = shelf.picture();

    done(saveLook(phones, "PHONE", null));
    assertThat(lookOf(phones)).isEqualTo(new Look("PHONE", null));

    done(saveLook(phones, "PHONE", first));
    assertThat(lookOf(phones)).isEqualTo(new Look("PHONE", first));

    done(saveLook(phones, "PHONE", second));
    assertThat(lookOf(phones)).isEqualTo(new Look("PHONE", second));

    done(saveLook(phones, "PHONE", null));
    assertThat(lookOf(phones)).as("the icon stays for when the picture goes").isEqualTo(new Look("PHONE", null));

    done(saveLook(phones, null, null));
    assertThat(lookOf(phones)).isEqualTo(new Look(null, null));
    assertThat(lookOf(tablets)).isEqualTo(new Look("TABLET", ofTablets));
  }

  /** I4. */
  @Test
  void aNewCategoryHasNeither() {
    JsonNode look = read(phones).required("look");

    assertThat(look.path("icon").isNull()).isTrue();
    assertThat(look.path("picture").isNull()).isTrue();
  }

  /** I5. */
  @Test
  void aPictureThatMediaDoesNotKnowIsRefused() {
    Answer answer = saveLook(phones, "PHONE", UUID.randomUUID().toString());

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("category_picture_unknown");
    assertThat(read(phones).at("/category/version").asLong()).isZero();
    assertThat(lookOf(phones)).isEqualTo(new Look(null, null));
  }

  /** I6. */
  @Test
  void anIconOutsideTheListIsRefused() {
    Answer answer = saveLook(phones, "PHONES", null);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("malformed_body");
    assertThat(lookOf(phones)).isEqualTo(new Look(null, null));
  }

  /** I7. */
  @Test
  void aCategoryInsideAnotherHasNoLook() {
    String covers = shelf.categoryInside(phones, "Covers");

    for (Answer refused :
        List.of(saveLook(covers, "PHONE", null), saveLook(covers, null, shelf.picture()))) {
      assertThat(refused.status()).isEqualTo(409);
      assertThat(refused.code()).isEqualTo("category_look_only_at_the_top");
    }
    assertThat(read(covers).at("/category/version").asLong()).isZero();

    done(saveLook(covers, null, null));
  }

  /** I8. */
  @Test
  void aCategoryWithALookMovesOnlyWithoutIt() {
    String covers = shelf.category("Covers");
    done(saveLook(covers, "PHONE", null));

    Answer refused = move(covers, phones);

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("category_look_only_at_the_top");
    assertThat(read(covers).at("/category/parent").isNull()).isTrue();

    done(saveLook(covers, null, null));
    done(move(covers, phones));
    assertThat(read(covers).at("/category/parent").asString()).isEqualTo(phones);
  }

  /** I9: the category's form and the look's form count up one version, so neither undoes the other. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    long seen = read(phones).at("/category/version").asLong();
    done(browser.put(CATEGORIES + "/" + phones + "?version=" + seen, Map.of("name", "Mobile phones")));

    Answer lateLook = browser.put(lookAt(phones, seen), look("PHONE", null));

    assertThat(lateLook.status()).isEqualTo(409);
    assertThat(lateLook.code()).isEqualTo("concurrent_update");
    assertThat(lookOf(phones)).isEqualTo(new Look(null, null));

    long now = read(phones).at("/category/version").asLong();
    done(browser.put(lookAt(phones, now), look("PHONE", null)));

    Answer lateName =
        browser.put(CATEGORIES + "/" + phones + "?version=" + now, Map.of("name", "Phones"));

    assertThat(lateName.status()).isEqualTo(409);
    assertThat(lateName.code()).isEqualTo("concurrent_update");
    assertThat(read(phones).at("/category/name").asString()).isEqualTo("Mobile phones");
  }

  /** I10. */
  @Test
  void twoAdminsAtOnceGetOneSaveAndOneRefusal() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String address = lookAt(phones, read(phones).at("/category/version").asLong());
      String icon = ICONS.get(2 * round);
      String otherIcon = ICONS.get(2 * round + 1);

      List<Answer> answers =
          atOnce(
              () -> browser.put(address, look(icon, null)),
              () -> other.put(address, look(otherIcon, null)));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
      String won = answers.get(0).status() == 204 ? icon : otherIcon;
      assertThat(lookOf(phones)).as("round %d", round).isEqualTo(new Look(won, null));
    }
  }

  /** I11. */
  @Test
  void everyChangeIsInTheHistory() {
    String first = shelf.picture();
    String second = shelf.picture();

    done(saveLook(phones, "PHONE", first));
    long version = read(phones).at("/category/version").asLong();
    done(saveLook(phones, "PHONE", first));
    assertThat(read(phones).at("/category/version").asLong())
        .as("a save that changes nothing")
        .isEqualTo(version);
    done(saveLook(phones, "PHONE", second));
    assertThat(browser.delete(CATEGORIES + "/" + phones).status()).isEqualTo(204);

    assertThat(AuditLog.of(database, admin, phones, 4))
        .containsExactly(
            "CATEGORY_ADDED CATEGORY_NAME null->Phones",
            "CATEGORY_CHANGED CATEGORY_ICON null->PHONE, CATEGORY_PICTURE null->" + first,
            "CATEGORY_CHANGED CATEGORY_PICTURE " + first + "->" + second,
            "CATEGORY_DELETED CATEGORY_ICON PHONE->null, CATEGORY_NAME Phones->null, CATEGORY_PICTURE "
                + second
                + "->null");
  }

  /** I12: the database takes each name that our code knows. */
  @Test
  void theDatabaseKnowsEachIcon() {
    for (String icon : ICONS) {
      database.update("UPDATE catalog.categories SET icon = ? WHERE id = ?::uuid", icon, phones);
    }
    assertThat(lookOf(phones).icon()).isEqualTo(ICONS.getLast());
  }

  /** I13, I14. */
  @Test
  void everybodySeesTheLookAndTheNumberOnSale() {
    String acme = shelf.brand("Acme");
    String covers = shelf.categoryInside(phones, "Covers");
    String laptops = shelf.category("Laptops");
    shelf.publishedProduct("Galaxy A56", phones, acme);
    shelf.publishedProduct("Nord 5", phones, acme);
    shelf.publishedProduct("Clear case", covers, acme);
    shelf.publishedProduct("ThinkPad E14", laptops, acme);
    shelf.product(Shelf.form("Galaxy A57", phones, acme));
    String archived = shelf.publishedProduct("Galaxy A17", phones, acme);
    done(browser.post(shelf.change(archived, "/archive"), Map.of()));
    String picture = shelf.picture();
    done(saveLook(phones, "PHONE", picture));

    JsonNode all = everybody();

    JsonNode files = read(phones).at("/look/picture/files");
    assertThat(all.toString())
        .isEqualTo(
            """
            {"items":[{"slug":"laptops","name":"Laptops","icon":null,"picture":null,"products":1,"inside":[]},\
            {"slug":"phones","name":"Phones","icon":"PHONE","picture":{"files":%s},"products":3,"inside":[\
            {"slug":"covers","name":"Covers","products":1}]}]}"""
                .formatted(files));
    for (String slug : List.of("phones", "covers", "laptops")) {
      JsonNode list = JSON.readTree(new Browser(port).get("/api/v1/categories/" + slug + "/products").body());
      assertThat(productsOf(all, slug)).as(slug).isEqualTo(list.required("totalItems").asLong());
    }
  }

  /** I15: or the header of every page becomes slower with each category. */
  @Test
  void manyCategoriesAskAsOftenAsTwo() {
    String acme = shelf.brand("Acme");
    aCategoryWithAPictureAndOneInside(phones, acme, 0);
    aCategoryWithAPictureAndOneInside(shelf.category("Laptops"), acme, 1);
    var found = new ArrayList<JsonNode>();
    long few = statements.causedBy(() -> found.add(everybody()), "catalog", "media");
    long fewInMedia = statements.causedBy(() -> found.add(everybody()), "media");
    for (int number = 2; number < 10; number++) {
      aCategoryWithAPictureAndOneInside(shelf.category("More " + number), acme, number);
    }

    long many = statements.causedBy(() -> found.add(everybody()), "catalog", "media");
    long manyInMedia = statements.causedBy(() -> found.add(everybody()), "media");

    assertThat(found.get(0).required("items").size()).isEqualTo(2);
    assertThat(found.get(2).required("items").size()).isEqualTo(10);
    assertThat(found.get(2).required("items").valueStream().mapToInt(top -> top.required("inside").size()).sum())
        .as("20 categories in all")
        .isEqualTo(10);
    assertThat(many).isEqualTo(few).isEqualTo(2);
    assertThat(manyInMedia).isEqualTo(fewInMedia).isEqualTo(1);
  }

  private void aCategoryWithAPictureAndOneInside(String top, String brand, int number) {
    shelf.publishedProduct("Top product " + number, top, brand);
    shelf.publishedProduct("Inside product " + number, shelf.categoryInside(top, "Inside " + number), brand);
    done(saveLook(top, ICONS.get(number), shelf.picture()));
  }

  private record Look(String icon, String picture) {}

  private Look lookOf(String category) {
    JsonNode look = read(category).required("look");
    return new Look(
        look.path("icon").isNull() ? null : look.path("icon").asString(),
        look.path("picture").isNull() ? null : look.at("/picture/id").asString());
  }

  /** As the page does, which shows the newest version. */
  private Answer saveLook(String category, String icon, String picture) {
    return browser.put(lookAt(category, read(category).at("/category/version").asLong()), look(icon, picture));
  }

  private Answer move(String category, String parent) {
    JsonNode read = read(category).required("category");
    return browser.put(
        CATEGORIES + "/" + category + "?version=" + read.required("version").asLong(),
        Map.of("name", read.required("name").asString(), "parent", parent));
  }

  private static String lookAt(String category, long version) {
    return CATEGORIES + "/" + category + "/look?version=" + version;
  }

  private static Map<String, Object> look(String icon, String picture) {
    var look = new HashMap<String, Object>();
    look.put("icon", icon);
    look.put("picture", picture);
    return look;
  }

  private JsonNode read(String category) {
    Answer answer = browser.get(CATEGORIES + "/" + category);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private JsonNode everybody() {
    Answer answer = new Browser(port).get("/api/v1/categories");
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static long productsOf(JsonNode all, String slug) {
    for (JsonNode top : all.required("items")) {
      if (top.required("slug").asString().equals(slug)) {
        return top.required("products").asLong();
      }
      for (JsonNode inside : top.required("inside")) {
        if (inside.required("slug").asString().equals(slug)) {
          return inside.required("products").asLong();
        }
      }
    }
    throw new AssertionError("no category " + slug);
  }
}
