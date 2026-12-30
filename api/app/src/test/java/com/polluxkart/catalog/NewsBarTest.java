package com.polluxkart.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The sentence in the thin bar above the header of every page for shoppers (#438): what an admin writes, and what
 * everybody reads at {@code GET /api/v1/news-bar}. The ids are those of the test plan,
 * docs/design/test/issue-438-news-bar.md. That the website hears of a change is in {@link WebsiteNewsTest}. The bar is
 * one row that every test shares, so each test begins and ends without a sentence, as a new shop has it.
 */
@IntegrationTest
class NewsBarTest {

  private static final String BAR = "/api/v1/news-bar";
  private static final String ADMIN = "/api/v1/admin/catalog/news-bar";
  private static final String HOLIDAY =
      "No deliveries on 26 January. Orders placed before go out on 27 January.";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Person admin;
  private Browser browser;
  private Browser stranger;

  @BeforeEach
  void anAdminOfANewShop() {
    asANewShopHasIt();
    admin = people.admin(port);
    browser = admin.browser();
    stranger = new Browser(port);
  }

  @AfterEach
  void asANewShopHasIt() {
    asANewShopHasIt(database);
  }

  /** The version stays, because it only ever counts up. */
  static void asANewShopHasIt(JdbcTemplate database) {
    database.update("UPDATE catalog.news_bar SET sentence = NULL");
  }

  /** I1. */
  @Test
  void aNewShopHasNoBar() {
    assertThat(shown(stranger)).isEqualTo(JSON.readTree("{\"sentence\": null}"));

    JsonNode page = read(browser);
    assertThat(page.required("sentence").isNull()).isTrue();
    assertThat(page.required("version").isNumber()).isTrue();
  }

  /** I2: written, changed and taken away, read back from the table, by a stranger and in the history. */
  @Test
  void anAdminWritesChangesAndRemovesTheSentence() {
    long version = version();

    saved(save(browser, version, HOLIDAY));
    assertThat(database.queryForMap("SELECT sentence, version FROM catalog.news_bar"))
        .containsEntry("sentence", HOLIDAY)
        .containsEntry("version", version + 1);
    assertThat(read(browser).required("sentence").asString()).isEqualTo(HOLIDAY);
    assertThat(shown(stranger)).isEqualTo(JSON.valueToTree(Map.of("sentence", HOLIDAY)));

    saved(save(browser, version + 1, "No deliveries on 15 August."));
    assertThat(shown(stranger).required("sentence").asString()).isEqualTo("No deliveries on 15 August.");

    saved(save(browser, version + 2, null));
    assertThat(shown(stranger).required("sentence").isNull()).isTrue();
    assertThat(version()).isEqualTo(version + 3);

    assertThat(historyOf(admin, 3))
        .containsExactly(
            "null->" + HOLIDAY,
            HOLIDAY + "->No deliveries on 15 August.",
            "No deliveries on 15 August.->null");
  }

  /** I3: the bar is one line of text, and an empty one would be a bar without news. */
  @Test
  void whatWasTypedIsPutRight() {
    saved(save(browser, version(), "  No deliveries\n on\t26   January. "));
    assertThat(shown(stranger).required("sentence").asString()).isEqualTo("No deliveries on 26 January.");

    saved(save(browser, version(), " \n "));
    assertThat(shown(stranger).required("sentence").isNull()).as("only spaces").isTrue();
  }

  /** I4: plain text. The website draws it as it is, so nothing in it is ever a link or a tag. */
  @Test
  void whatLooksLikeCodeStaysText() {
    String typed = "<a href=\"https://example.com\">Read & see</a>";

    saved(save(browser, version(), typed));

    assertThat(shown(stranger).required("sentence").asString()).isEqualTo(typed);
  }

  /** I5: also when it is typed in another way, and when there is no bar to take away. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    JsonNode none = read(browser);
    saved(save(browser, version(), null));
    saved(save(browser, version(), "  "));
    assertThat(read(browser)).isEqualTo(none);

    saved(save(browser, version(), HOLIDAY));
    JsonNode before = read(browser);
    saved(save(browser, version(), HOLIDAY));
    saved(save(browser, version(), " " + HOLIDAY.replace(" ", "  ")));

    assertThat(read(browser)).isEqualTo(before);
    // An entry that nobody expected would come before this one.
    saved(save(browser, version(), null));
    assertThat(historyOf(admin, 2)).containsExactly("null->" + HOLIDAY, HOLIDAY + "->null");
  }

  /** I6: the second admin saw the same page, and must not undo what the first one saved. */
  @Test
  void twoAdminsWhoSawTheSameBarSaveOnce() throws Exception {
    long version = version();
    Person other = people.admin(port);

    List<Answer> answers =
        Browser.atOnce(
            () -> save(browser, version, "Written by the first."),
            () -> save(other.browser(), version, "Written by the second."));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    boolean first = answers.get(0).status() == 204;
    assertThat(answers.get(first ? 1 : 0).code()).isEqualTo("concurrent_update");
    String kept = first ? "Written by the first." : "Written by the second.";
    assertThat(shown(stranger).required("sentence").asString()).isEqualTo(kept);
    assertThat(version()).isEqualTo(version + 1);
    assertThat(historyOf(first ? admin : other, 1)).containsExactly("null->" + kept);
    assertThat(historyOf(first ? other : admin, 0)).as("the refused save left nothing").isEmpty();
  }

  /** I7. */
  @Test
  void aSaveWithAnOldVersionChangesNothing() {
    long version = version();
    saved(save(browser, version, HOLIDAY));
    JsonNode before = read(browser);

    for (String late : new String[] {"Too late.", null}) {
      Answer answer = save(browser, version, late);
      assertThat(answer.status()).as(late).isEqualTo(409);
      assertThat(answer.code()).isEqualTo("concurrent_update");
    }

    assertThat(read(browser)).isEqualTo(before);
    assertThat(browser.put(ADMIN, Map.of("sentence", "Any."))).as("without a version")
        .extracting(Answer::status)
        .isEqualTo(400);
  }

  /** I8: so that the bar stays thin. */
  @Test
  void aSentenceHasAnEnd() {
    saved(save(browser, version(), "x".repeat(120)));

    Answer answer = save(browser, version(), "y".repeat(121));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    JsonNode error = JSON.readTree(answer.body()).required("errors");
    assertThat(error.size()).isEqualTo(1);
    assertThat(error.get(0).required("field").asString()).isEqualTo("sentence");
    assertThat(error.get(0).required("code").asString()).isEqualTo("invalid_length");
    assertThat(shown(stranger).required("sentence").asString()).isEqualTo("x".repeat(120));
  }

  /** I9: everybody reads the same bar. Only an admin with a code reads its version, or changes it. */
  @Test
  void everybodyReadsTheBarAndOnlyAnAdminChangesIt() {
    saved(save(browser, version(), HOLIDAY));
    long version = version();
    var visitors =
        Map.of(
            "unauthenticated", stranger,
            "forbidden", people.shopper(port).browser(),
            "totp_required", people.adminWithoutCode(port).browser());

    visitors.forEach(
        (code, visitor) -> {
          assertThat(shown(visitor)).as(code).isEqualTo(JSON.valueToTree(Map.of("sentence", HOLIDAY)));
          for (Answer refused : List.of(visitor.get(ADMIN), save(visitor, version, "Not theirs."))) {
            assertThat(refused.status()).as(code).isEqualTo(code.equals("unauthenticated") ? 401 : 403);
            assertThat(refused.code()).isEqualTo(code);
          }
        });

    assertThat(shown(browser).required("sentence").asString()).isEqualTo(HOLIDAY);
    assertThat(version()).isEqualTo(version);
  }

  /** I10. */
  @Test
  void theBarTakesOneQuery() {
    assertThat(statements.causedBy(() -> shown(stranger), "catalog")).isEqualTo(1);
  }

  /** I11: one row, which the shop never adds to or takes away. */
  @Test
  void theDatabaseKeepsOneRow() {
    assertThat(
            database.queryForObject(
                """
                SELECT string_agg(right_name, ' ' ORDER BY right_name)
                  FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
                 WHERE has_table_privilege('catalog.news_bar', right_name)
                """,
                String.class))
        .isEqualTo("SELECT UPDATE");
    assertThat(database.queryForObject("SELECT count(*) FROM catalog.news_bar", Long.class)).isEqualTo(1);
  }

  /** I11: what the form says too. */
  @ParameterizedTest
  @ValueSource(strings = {"sentence = ''", "sentence = repeat('x', 121)"})
  void theDatabaseRefusesWhatIsNoSentence(String change) {
    assertThatThrownBy(() -> database.update("UPDATE catalog.news_bar SET " + change))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("news_bar_sentence_length");
    assertThatThrownBy(() -> database.update("UPDATE catalog.news_bar SET id = false"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("news_bar_one_row");
  }

  // Helpers.

  static Answer save(Browser who, long version, @Nullable String sentence) {
    var form = new HashMap<String, Object>();
    form.put("sentence", sentence);
    return who.put(ADMIN + "?version=" + version, form);
  }

  static JsonNode read(Browser admin) {
    return JSON.readTree(good(admin.get(ADMIN)).body());
  }

  private long version() {
    return read(browser).required("version").asLong();
  }

  private static JsonNode shown(Browser who) {
    return JSON.readTree(good(who.get(BAR)).body());
  }

  private static Answer good(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return answer;
  }

  private static void saved(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
  }

  /** What one admin did to the bar, oldest first. The entries come shortly after the save. */
  private List<String> historyOf(Person who, int expected) {
    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    new ArrayList<>(
                        database.queryForList(
                            """
                            SELECT coalesce(change ->> 'before', 'null') || '->' || coalesce(change ->> 'after', 'null')
                              FROM audit.audit_log, jsonb_array_elements(changes) change
                             WHERE action = 'NEWS_BAR_CHANGED' AND change ->> 'field' = 'NEWS_BAR_SENTENCE'
                               AND subject IS NULL AND actor = 'ADMIN' AND actor_id = ?
                             ORDER BY happened_at
                            """,
                            String.class,
                            who.id())),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }
}
