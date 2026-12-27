package com.polluxkart.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The page of the log for admins, over a real database with the rights of the running shop. The log is
 * shared by every test and nothing can be deleted from it, so each test looks for what only it wrote: its
 * own subject, its own actor, or days that nobody else uses.
 */
@IntegrationTest
class AuditAdminTest {

  private static final String LOG = "/api/v1/admin/audit";
  private static final JsonMapper JSON = new JsonMapper();
  private static final Instant NOON = Instant.parse("2026-12-21T06:30:00Z");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private final String subject = UUID.randomUUID().toString();

  @BeforeEach
  void anAdmin() {
    admin = people.admin(port);
  }

  @Test
  void anAdminReadsAnEntryWithEverythingThatItSays() {
    UUID id =
        write(
            NOON,
            "ADMIN",
            admin.id(),
            "SKU_CHANGED",
            subject,
            """
            [{"field": "PRICE_PAISE", "before": "129900", "after": "119900"},
             {"field": "SKU_ACTIVE", "before": null, "after": "true"}]
            """,
            "request-of-the-admin");

    JsonNode page = read("subject=" + subject);

    assertThat(page.path("nextCursor").isNull()).isTrue();
    assertThat(page.path("items")).hasSize(1);
    JsonNode entry = page.path("items").get(0);
    assertThat(names(entry))
        .containsExactlyInAnyOrder(
            "id", "happenedAt", "actor", "actorId", "action", "subject", "changes", "requestId");
    assertThat(entry.path("id").asString()).isEqualTo(id.toString());
    assertThat(entry.path("happenedAt").asString()).isEqualTo("2026-12-21T06:30:00Z");
    assertThat(entry.path("actor").asString()).isEqualTo("ADMIN");
    assertThat(entry.path("actorId").asString()).isEqualTo(admin.id().toString());
    assertThat(entry.path("action").asString()).isEqualTo("SKU_CHANGED");
    assertThat(entry.path("subject").asString()).isEqualTo(subject);
    assertThat(entry.path("requestId").asString()).isEqualTo("request-of-the-admin");
    JsonNode changes = entry.path("changes");
    assertThat(changes).hasSize(2);
    assertThat(names(changes.get(0))).containsExactlyInAnyOrder("field", "before", "after");
    assertThat(changes.get(0).path("field").asString()).isEqualTo("PRICE_PAISE");
    assertThat(changes.get(0).path("before").asString()).isEqualTo("129900");
    assertThat(changes.get(0).path("after").asString()).isEqualTo("119900");
    assertThat(changes.get(1).path("before").isNull()).isTrue();
    assertThat(changes.get(1).path("after").asString()).isEqualTo("true");
  }

  @Test
  void whatTheShopDidHasNoAccountAndNoRequest() {
    write(NOON, "SHOP", null, "LOW_STOCK_LIMIT_CHANGED", subject, "[]", null);

    JsonNode entry = read("subject=" + subject).path("items").get(0);

    assertThat(entry.path("actor").asString()).isEqualTo("SHOP");
    assertThat(entry.path("actorId").isNull()).isTrue();
    assertThat(entry.path("requestId").isNull()).isTrue();
    assertThat(entry.path("changes")).isEmpty();
  }

  /** Two entries of one moment follow their ids, or a page could end between them in either order. */
  @Test
  void theNewestComeFirstAndTheIdDecidesBetweenEntriesOfOneMoment() {
    UUID oldest = write(NOON.minusSeconds(60));
    UUID newest = write(NOON.plusSeconds(60));
    UUID one = write(NOON);
    UUID other = write(NOON);
    List<UUID> sameMoment = new ArrayList<>(List.of(one, other));
    // The database orders ids by their bytes, as their text does. Java's own order of UUIDs differs.
    sameMoment.sort(Comparator.comparing(UUID::toString).reversed());

    assertThat(ids(read("subject=" + subject)))
        .containsExactly(newest, sameMoment.get(0), sameMoment.get(1), oldest);
  }

  @Test
  void pagesGoBackUntilTheOldestAndShowEachEntryOnce() {
    List<UUID> written = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      written.add(write(NOON.minusSeconds(i * 60L)));
    }

    List<JsonNode> pages = allPages("subject=" + subject + "&size=3");

    assertThat(pages).hasSize(3);
    assertThat(pages.stream().flatMap(page -> ids(page).stream()))
        .containsExactlyElementsOf(written);
  }

  /** A page can end between two entries of one moment. The next one goes on with the other. */
  @Test
  void entriesOfOneMomentAreSplitOverPagesAndNoneIsLost() {
    List<UUID> sameMoment = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      sameMoment.add(write(NOON));
    }
    sameMoment.sort(Comparator.comparing(UUID::toString).reversed());

    List<JsonNode> pages = allPages("subject=" + subject + "&size=2");

    assertThat(pages).hasSize(3);
    assertThat(pages.stream().flatMap(page -> ids(page).stream()))
        .as("five entries of one moment over pages of two")
        .containsExactlyElementsOf(sameMoment);
  }

  /** A page that ends exactly at the last entry says so, rather than leading to an empty one. */
  @Test
  void aFullLastPageHasNoNextCursor() {
    write(NOON);
    write(NOON.minusSeconds(60));

    assertThat(read("subject=" + subject + "&size=2").path("nextCursor").isNull()).isTrue();
    assertThat(read("subject=" + subject + "&size=1").path("nextCursor").isNull()).isFalse();
  }

  /** Admins keep working while somebody reads, and what they do goes before the first page. */
  @Test
  void entriesThatArriveWhileSomebodyReadsNeitherRepeatNorPushOthersOn() {
    List<UUID> written = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      written.add(write(NOON.minusSeconds(i * 60L)));
    }

    JsonNode first = read("subject=" + subject + "&size=2");
    List<UUID> arrived = List.of(write(NOON.plusSeconds(1)), write(NOON.plusSeconds(2)));
    JsonNode second = read("subject=" + subject + "&size=2" + after(first));
    arrived = new ArrayList<>(arrived);
    arrived.add(write(NOON.plusSeconds(3)));
    JsonNode third = read("subject=" + subject + "&size=2" + after(second));

    List<UUID> seen = new ArrayList<>(ids(first));
    seen.addAll(ids(second));
    seen.addAll(ids(third));
    assertThat(seen).containsExactlyElementsOf(written);
    assertThat(third.path("nextCursor").isNull()).isTrue();
    assertThat(ids(read("subject=" + subject + "&size=3"))).containsExactlyElementsOf(arrived.reversed());
  }

  @Test
  void aCursorThatIsInNoEntryGivesAnEmptyPage() {
    write(NOON);

    JsonNode page = read("subject=" + subject + "&cursor=" + UUID.randomUUID());

    assertThat(page.path("items")).isEmpty();
    assertThat(page.path("nextCursor").isNull()).isTrue();
  }

  @Test
  void theKindOfActionFindsOnlyThatKind() {
    UUID disabled = write(NOON, "ADMIN", admin.id(), "USER_DISABLED", subject, "[]", null);
    write(NOON, "ADMIN", admin.id(), "USER_ENABLED", subject, "[]", null);

    assertThat(ids(read("subject=" + subject + "&action=USER_DISABLED")))
        .containsExactly(disabled);
  }

  /** Also an admin's work on other things, and never somebody else's work on the same thing. */
  @Test
  void theActorFindsWhatOnePersonDid() {
    UUID someone = UUID.randomUUID();
    UUID mine = write(NOON, "ADMIN", someone, "BRAND_ADDED", subject, "[]", null);
    UUID elsewhere =
        write(NOON.minusSeconds(60), "ADMIN", someone, "BRAND_ADDED", "another", "[]", null);
    write(NOON, "ADMIN", admin.id(), "BRAND_RENAMED", subject, "[]", null);

    assertThat(ids(read("actor=" + someone))).containsExactly(mine, elsewhere);
  }

  @Test
  void theSubjectFindsWhatWasDoneToOneThing() {
    UUID mine = write(NOON);
    write(NOON, "ADMIN", admin.id(), "PRODUCT_CHANGED", subject + "x", "[]", null);

    assertThat(ids(read("subject=" + subject))).containsExactly(mine);
  }

  @Test
  void filtersCombineAndAllMustHold() {
    UUID someone = UUID.randomUUID();
    UUID both = write(NOON, "ADMIN", someone, "STOCK_ADJUSTED", subject, "[]", null);
    write(NOON, "ADMIN", someone, "STOCK_RECEIVED", subject, "[]", null);
    write(NOON, "ADMIN", admin.id(), "STOCK_ADJUSTED", subject, "[]", null);
    write(NOON, "ADMIN", someone, "STOCK_ADJUSTED", "elsewhere", "[]", null);
    write(Instant.parse("2026-12-19T06:30:00Z"), "ADMIN", someone, "STOCK_ADJUSTED", subject, "[]", null);

    assertThat(
            ids(
                read(
                    "action=STOCK_ADJUSTED&actor="
                        + someone
                        + "&subject="
                        + subject
                        + "&from=2026-12-20&to=2026-12-21")))
        .containsExactly(both);
  }

  /** 18:30 in London is midnight in India, so a day of the filter begins there. */
  @Test
  void aDayIsADayInIndia() {
    UUID lateOnTheFourteenth = write(Instant.parse("2087-03-14T18:29:59Z"));
    UUID earlyOnTheFifteenth = write(Instant.parse("2087-03-14T18:30:00Z"));
    UUID lateOnTheFifteenth = write(Instant.parse("2087-03-15T18:29:59Z"));
    UUID earlyOnTheSixteenth = write(Instant.parse("2087-03-15T18:30:00Z"));

    assertThat(ids(read("subject=" + subject + "&from=2087-03-15&to=2087-03-15")))
        .containsExactly(lateOnTheFifteenth, earlyOnTheFifteenth);
    assertThat(ids(read("subject=" + subject + "&to=2087-03-14")))
        .containsExactly(lateOnTheFourteenth);
    assertThat(ids(read("subject=" + subject + "&from=2087-03-16")))
        .containsExactly(earlyOnTheSixteenth);
  }

  @Test
  void theFirstDayAfterTheLastMatchesNothing() {
    write(NOON);

    assertThat(read("subject=" + subject + "&from=2026-12-22&to=2026-12-20").path("items"))
        .isEmpty();
  }

  /** The database cannot hold such a day, and must not answer 500 for it. */
  @Test
  void aDayFarAwayIsTheSameAsNoDay() {
    UUID mine = write(NOON);

    assertThat(ids(read("subject=" + subject + "&from=0001-01-01&to=9999-12-31")))
        .containsExactly(mine);
    assertThat(ids(read("subject=" + subject + "&from=1999-12-31&to=" + encoded("+999999999-12-31"))))
        .containsExactly(mine);
    assertThat(read("subject=" + subject + "&from=" + encoded("+999999999-12-31")).path("items"))
        .isEmpty();
    assertThat(read("subject=" + subject + "&to=" + encoded("-999999999-01-01")).path("items"))
        .isEmpty();
  }

  /** What a form sends for a choice that is left open. */
  @Test
  void anEmptyFilterIsNoFilter() {
    UUID mine = write(NOON);

    assertThat(ids(read("subject=" + subject + "&action=&actor=&from=&to=&cursor=")))
        .containsExactly(mine);
    assertThat(read("subject=+&size=1").path("items")).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "action=NO_SUCH_ACTION",
        "actor=nobody",
        "cursor=1",
        "from=2026-13-01",
        "to=21-12-2026",
        "size=0",
        "size=101",
      })
  void aWrongFilterIsRefused(String filter) {
    Answer answer = admin.browser().get(LOG + "?" + filter);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
  }

  @Test
  void aSubjectOfMoreThan100LettersIsRefused() {
    assertThat(admin.browser().get(LOG + "?subject=" + "x".repeat(100)).status()).isEqualTo(200);
    assertThat(admin.browser().get(LOG + "?subject=" + "x".repeat(101)).status()).isEqualTo(400);
  }

  @Test
  void onlyAnAdminWithTheCodeMayRead() {
    write(NOON);

    assertThat(people.shopper(port).browser().get(LOG).status()).isEqualTo(403);
    assertThat(new Browser(port).get(LOG).status()).isEqualTo(401);
  }

  /** Nothing in the program can change or delete an entry, and there is no address that tries. */
  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void noAddressChangesTheLog(String method) {
    UUID mine = write(NOON);

    assertThat(admin.browser().call(method, LOG).status()).isIn(403, 405);
    assertThat(admin.browser().call(method, LOG + "/" + mine).status()).isIn(403, 404, 405);
    assertThat(ids(read("subject=" + subject))).containsExactly(mine);
    assertThat(read("subject=" + subject).path("items").get(0).path("action").asString())
        .isEqualTo("PRODUCT_CHANGED");
  }

  /** Reading is no change, so it writes no entry, as everywhere in the admin area. */
  @Test
  void readingWritesNoEntry() {
    read("");
    read("action=USER_DISABLED");

    assertThat(read("actor=" + admin.id()).path("items")).isEmpty();
  }

  /** The whole way: an admin disables a shopper's account, and finds who did it, and what changed. */
  @Test
  void aChangeThatAnAdminMadeIsInTheLog() {
    Person shopper = people.shopper(port);
    Answer disabled =
        admin
            .browser()
            .put("/api/v1/admin/users/" + shopper.id() + "/status", Map.of("status", "DISABLED"));
    assertThat(disabled.status()).as(disabled.body()).isEqualTo(204);

    JsonNode entry =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(() -> read("subject=" + shopper.id()).path("items"), items -> !items.isEmpty())
            .get(0);

    assertThat(entry.path("action").asString()).isEqualTo("USER_DISABLED");
    assertThat(entry.path("actor").asString()).isEqualTo("ADMIN");
    assertThat(entry.path("actorId").asString()).isEqualTo(admin.id().toString());
    assertThat(entry.path("changes").get(0).path("field").asString()).isEqualTo("USER_STATUS");
    assertThat(entry.path("changes").get(0).path("before").asString()).isEqualTo("ACTIVE");
    assertThat(entry.path("changes").get(0).path("after").asString()).isEqualTo("DISABLED");
    assertThat(ids(read("actor=" + admin.id() + "&action=USER_DISABLED")))
        .containsExactly(UUID.fromString(entry.path("id").asString()));
  }

  private UUID write(Instant at) {
    return write(at, "ADMIN", admin.id(), "PRODUCT_CHANGED", subject, "[]", null);
  }

  /** As the shop writes it: the shop may add entries, and nothing more. */
  private UUID write(
      Instant at,
      String actor,
      @Nullable UUID actorId,
      String action,
      String about,
      String changes,
      @Nullable String requestId) {
    UUID id = UUID.randomUUID();
    database.update(
        """
        INSERT INTO audit.audit_log
            (id, happened_at, actor, actor_id, action, subject, changes, request_id)
        VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
        """,
        id,
        Timestamp.from(at),
        actor,
        actorId,
        action,
        about,
        changes,
        requestId);
    return id;
  }

  private JsonNode read(String filters) {
    Answer answer = admin.browser().get(LOG + "?" + filters);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /**
   * Every page, from the first to the one without a next cursor. It stops after 20, so a cursor that leads
   * back to the same page fails the test, rather than running for ever.
   */
  private List<JsonNode> allPages(String filters) {
    List<JsonNode> pages = new ArrayList<>();
    String cursor = null;
    do {
      JsonNode page = read(filters + after(cursor));
      pages.add(page);
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asString();
    } while (cursor != null && pages.size() < 20);
    assertThat(cursor).as("the pages never end").isNull();
    return pages;
  }

  private static String after(JsonNode page) {
    return after(page.path("nextCursor").asString());
  }

  private static String after(@Nullable String cursor) {
    return cursor == null ? "" : "&cursor=" + cursor;
  }

  private static List<UUID> ids(JsonNode page) {
    return StreamSupport.stream(page.path("items").spliterator(), false)
        .map(entry -> UUID.fromString(entry.path("id").asString()))
        .toList();
  }

  private static List<String> names(JsonNode node) {
    return List.copyOf(node.propertyNames());
  }

  private static String encoded(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
