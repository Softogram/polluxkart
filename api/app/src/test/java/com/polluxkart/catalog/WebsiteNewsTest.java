package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.BRANDS;
import static com.polluxkart.catalog.Shelf.CATEGORIES;
import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Photo;
import com.polluxkart.invoice.TaxSettingsPage;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the website hears about changes, so that nobody sees an old price. */
@IntegrationTest
class WebsiteNewsTest {

  /** One call that the website got. */
  private record Call(String request, String secret, String body) {}

  private static final BlockingQueue<Call> CALLS = new LinkedBlockingQueue<>();
  private static final HttpServer WEBSITE = startWebsite();
  private static volatile int answer;

  /** When the test before began, by the shop's clock, which writes when each news was published. */
  private static volatile Instant testBefore;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Browser browser;
  private Shelf shelf;
  private String phones;
  private String samsung;

  private static HttpServer startWebsite() {
    try {
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/",
          exchange -> {
            CALLS.add(
                new Call(
                    exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    new String(exchange.getRequestBody().readAllBytes())));
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
          });
      server.start();
      return server;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void useTheStandIn(DynamicPropertyRegistry settings) {
    settings.add("polluxkart.website.address", () -> "http://127.0.0.1:" + WEBSITE.getAddress().getPort());
  }

  @AfterAll
  static void stopTheWebsite() {
    WEBSITE.stop(0);
  }

  @BeforeEach
  void anEmptyShop() {
    // A test may end while the website has yet to hear its news, which then came among the next test's calls: on
    // GitHub, the publish and the archive of itHearsNothingOfASaveWithoutAChange did. So wait until the news of the
    // test before is heard, and only its: what another test class left behind is not for this website.
    if (testBefore != null) {
      await()
          .atMost(10, TimeUnit.SECONDS)
          .until(
              () ->
                  database.queryForObject(
                          """
                          SELECT count(*) FROM platform.event_publication
                           WHERE listener_id = 'catalog.tell_website' AND publication_date >= ?
                             AND completion_date IS NULL AND status <> 'FAILED'
                          """,
                          Integer.class,
                          Timestamp.from(testBefore))
                      == 0);
    }
    Shelf.empty(database);
    database.update("DELETE FROM platform.event_publication WHERE listener_id = 'catalog.tell_website'");
    CALLS.clear();
    testBefore = Instant.now();
    answer = 204;
    browser = people.admin(port).browser();
    shelf = new Shelf(browser);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
  }

  @Test
  void itHearsWhatShoppersSeeAndNothingElse() throws Exception {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(browser.post(shelf.change(id, "/skus"), sku("A56", 200_00, Map.of())));
    done(browser.put(shelf.change(id, "/specifications"), Map.of("items", List.of())));
    done(shelf.illustrate(id, shown(shelf.picture(), "Galaxy A56 from the front")));

    done(browser.post(shelf.change(id, "/publish"), Map.of()));

    Call first = CALLS.poll(10, TimeUnit.SECONDS);
    assertThat(first.request()).isEqualTo("POST /internal/revalidate");
    assertThat(first.secret()).isEqualTo("Bearer made-up-secret-of-the-website-32");
    assertThat(tagsIn(first))
        .containsExactlyInAnyOrder(
            "home", "search", "product:samsung-galaxy-a56", "category:phones", "brand:samsung");

    String sku = shelf.read(id).required("skus").get(0).required("id").asString();
    done(browser.put(shelf.change(id, "/skus/" + sku), sku("A56", 100_00, Map.of())));
    assertThat(nextTags()).contains("product:samsung-galaxy-a56");
    done(shelf.illustrate(id, shown(shelf.picture(), "Galaxy A56 from the back")));
    assertThat(nextTags()).contains("product:samsung-galaxy-a56");
    done(browser.post(shelf.change(id, "/archive"), Map.of()));
    assertThat(nextTags()).contains("product:samsung-galaxy-a56");

    done(browser.put(shelf.change(id, ""), form("Galaxy A56 5G", phones, samsung)));
    done(browser.post(shelf.change(id, "/publish"), Map.of()));
    assertThat(nextTags()).contains("product:samsung-galaxy-a56");
    assertThat(CALLS).as("nobody saw the change before").isEmpty();
  }

  @Test
  void itHearsOfBothPlacesWhenAProductMoves() throws Exception {
    String audio = shelf.category("Audio");
    String earbuds = shelf.categoryInside(audio, "Earbuds");
    String boat = shelf.brand("boAt");
    String id = shelf.publishedProduct("Airdopes 141", phones, samsung);
    nextTags();

    done(browser.put(shelf.change(id, ""), form("Airdopes 141", earbuds, boat)));

    assertThat(nextTags())
        .contains("category:phones", "category:earbuds", "category:audio")
        .contains("brand:samsung", "brand:boat");
  }

  @Test
  void itHearsOfAnotherNameForACategoryOrABrand() throws Exception {
    done(browser.put(BRANDS + "/" + samsung + "?version=0", Map.of("name", "Samsung India")));
    assertThat(nextTags()).containsExactlyInAnyOrder("home", "search", "products", "brand:samsung");

    done(browser.put(CATEGORIES + "/" + phones + "?version=0", Map.of("name", "Mobile phones")));
    assertThat(nextTags()).containsExactlyInAnyOrder("home", "search", "products", "category:phones");
  }

  /**
   * N1 of docs/design/test/issue-436-category-picture.md. The icon and the picture stand in the list of categories that
   * the header, the footer and the tiles of the front page share, kept under "home".
   */
  @Test
  void itHearsOfAnotherLookOfACategoryAndNothingOfTheSameAgain() throws Exception {
    var look = new HashMap<String, Object>();
    look.put("icon", "PHONE");
    look.put("picture", shelf.picture());

    done(browser.put(CATEGORIES + "/" + phones + "/look?version=0", look));
    assertThat(nextTags()).containsExactlyInAnyOrder("home", "search", "category:phones");

    done(browser.put(CATEGORIES + "/" + phones + "/look?version=1", look));
    assertThat(CALLS.poll(1, TimeUnit.SECONDS)).as("the same look again").isNull();
    assertThat(states()).hasSize(1);
  }

  /** The name of a brand stands on every card, beside the filter, and on the page of each product. */
  @Test
  void itHearsWhichCategoriesNameABrandThatGetsAnotherName() throws Exception {
    String audio = shelf.category("Audio");
    String earbuds = shelf.categoryInside(audio, "Earbuds");
    shelf.publishedProduct("Galaxy Buds 4", earbuds, samsung);
    nextTags();
    shelf.publishedProduct("Nord 5", phones, shelf.brand("OnePlus"));
    nextTags();
    shelf.product(form("Galaxy A57", phones, samsung));

    done(browser.put(BRANDS + "/" + samsung + "?version=0", Map.of("name", "Samsung India")));

    assertThat(nextTags())
        .containsExactlyInAnyOrder(
            "home", "search", "products", "brand:samsung", "category:earbuds", "category:audio");
  }

  /** The page of a brand offers its categories as a filter. */
  @Test
  void itHearsWhichBrandsNameACategoryThatGetsAnotherName() throws Exception {
    shelf.publishedProduct("Galaxy A56", phones, samsung);
    nextTags();
    shelf.publishedProduct("Nord Buds 3", shelf.category("Audio"), shelf.brand("OnePlus"));
    nextTags();
    shelf.product(form("Phone 3a", phones, shelf.brand("Nothing")));

    done(browser.put(CATEGORIES + "/" + phones + "?version=0", Map.of("name", "Mobile phones")));

    assertThat(nextTags())
        .containsExactlyInAnyOrder(
            "home", "search", "products", "category:phones", "brand:samsung");
  }

  /** Shoppers see them on the page of each product, in this order. */
  @Test
  void itHearsOfSpecificationsThatChangeTheirLabelOrTheirPlace() throws Exception {
    shelf.field(phones, "TEXT", "Chip", Map.of());
    String size = shelf.field(phones, "TEXT", "Size", Map.of());
    String address = CATEGORIES + "/" + phones + "/fields/" + size;
    assertThat(CALLS).as("no product has a value yet").isEmpty();

    done(browser.post(address + "/move-up", Map.of()));
    assertThat(nextTags()).contains("products", "category:phones");

    var form = new HashMap<String, Object>();
    form.putAll(Map.of("kind", "TEXT", "label", "Weight", "group", "General", "choices", List.of()));
    form.putAll(Map.of("filterable", false, "comparable", false, "variant", false));
    done(browser.put(address + "?version=0", form));
    assertThat(nextTags()).contains("products", "category:phones");
  }

  /**
   * N1 of docs/design/test/issue-171-seller-details-footer.md. Every page shows who sells in its footer (#171), and
   * the website keeps it under one tag. The news of a change is stored with the change, so a save that is answered has
   * its news already, or never gets one.
   */
  @Test
  void itHearsOfOtherSellerDetailsAndOfNothingElseInTheTaxSettings() throws Exception {
    int before = sellerNews();
    try {
      done(TaxSettingsPage.save(browser, TaxSettingsPage.form()));
      assertThat(nextTags()).containsExactly("seller");
      done(TaxSettingsPage.saveContact(browser, TaxSettingsPage.contact()));
      assertThat(nextTags()).containsExactly("seller");
      done(TaxSettingsPage.save(browser, TaxSettingsPage.formWith("city", "Kanpur")));
      assertThat(nextTags()).containsExactly("seller");
      assertThat(sellerNews() - before).isEqualTo(3);

      // A new prefix tells nobody either: invoice.internal.SellerNewsTest, in a year without invoices.
      done(TaxSettingsPage.save(browser, TaxSettingsPage.formWith("city", "Kanpur")));
      done(TaxSettingsPage.saveContact(browser, TaxSettingsPage.contact()));
      long signature = TaxSettingsPage.read(browser).required("signature").required("version").asLong();
      done(browser.replace(TaxSettingsPage.SIGNATURE + "?version=" + signature, "image/jpeg", Photo.jpeg(300, 120)));

      assertThat(sellerNews() - before).as("a signature and saves without a change").isEqualTo(3);
      assertThat(CALLS.poll(1, TimeUnit.SECONDS)).isNull();
    } finally {
      TaxSettingsPage.asANewShopHasThem(database);
    }
  }

  /**
   * N1 of docs/design/test/issue-438-news-bar.md. The bar above the header of every page (#438) is kept under a tag of
   * its own, so a new sentence makes no list of products old.
   */
  @Test
  void itHearsOfANewSentenceAboveTheHeaderAndOfNothingElse() throws Exception {
    try {
      long version = NewsBarTest.read(browser).required("version").asLong();
      done(NewsBarTest.save(browser, version, "No deliveries on 26 January."));
      assertThat(nextTags()).containsExactly("news-bar");
      done(NewsBarTest.save(browser, version + 1, null));
      assertThat(nextTags()).containsExactly("news-bar");
      assertThat(states()).hasSize(2);

      done(NewsBarTest.save(browser, version + 2, null));
      assertThat(NewsBarTest.save(browser, version, "Too late.").status()).isEqualTo(409);

      assertThat(states()).as("the same again, and a refused save").hasSize(2);
      assertThat(CALLS).isEmpty();
    } finally {
      NewsBarTest.asANewShopHasIt(database);
    }
  }

  @Test
  void itHearsNothingOfASaveWithoutAChange() {
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    assertThat(states()).hasSize(1);

    done(browser.put(shelf.change(id, ""), form("Galaxy A56", phones, samsung)));
    assertThat(states()).hasSize(1);

    done(browser.post(shelf.change(id, "/archive"), Map.of()));
    assertThat(states()).hasSize(2);
  }

  @Test
  void whileItIsGoneTheChangeIsSavedAndTheNewsWaits() throws Exception {
    answer = 503;

    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);

    nextTags();
    assertThat(shelf.read(id).required("status").asString()).isEqualTo("PUBLISHED");
    await()
        .atMost(10, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(states()).containsExactly("FAILED"));
  }

  /**
   * How often invoice told of other seller details, ever. A test counts what it adds, and never what came since a
   * moment: the library that stores the news dates it by the shop's clock. The tests of identity move theirs an hour
   * and more ahead, and on GitHub their data export saved the settings before this test began, so its news bore a
   * later moment.
   */
  private int sellerNews() {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = 'app.seller_changed'", Integer.class);
  }

  /** One for each report. It is stored together with the change, so it is there when the change is. */
  private List<String> states() {
    return database.queryForList(
        "SELECT status FROM platform.event_publication WHERE listener_id = 'catalog.tell_website'",
        String.class);
  }

  private static List<String> nextTags() throws InterruptedException {
    Call call = CALLS.poll(10, TimeUnit.SECONDS);
    assertThat(call).as("the website heard nothing").isNotNull();
    return tagsIn(call);
  }

  private static List<String> tagsIn(Call call) {
    return new JsonMapper()
        .readTree(call.body())
        .required("tags")
        .valueStream()
        .map(JsonNode::asString)
        .toList();
  }
}
