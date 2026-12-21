package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.TableOwner;
import com.polluxkart.identity.api.ConsentPurpose;
import com.polluxkart.identity.api.ConsentsApi;
import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What each shopper agreed to, from the form and Google's answer to the rows that are the shop's proof. */
class ConsentsTest extends IdentityIntegrationTest {

  private static final String CONSENTS = "/api/v1/me/consents";
  private static final String MARKETING = CONSENTS + "/marketing-emails";
  private static final String RAHUL = "rahul@example.com";
  private static final String PRIYA_AT_GOOGLE = "10923847561029384756102";
  private static final JsonMapper JSON = new JsonMapper();

  @Autowired private ConsentsApi api;

  /** A record as text: its purpose, its version, and whether it has ended. */
  private List<String> records(UUID user) {
    return database.queryForList(
        """
        SELECT purpose || ' ' || policy_version || CASE WHEN withdrawn_at IS NULL THEN '' ELSE ' ended' END
          FROM identity.consents WHERE user_id = ? ORDER BY granted_at, id
        """,
        String.class,
        user);
  }

  private Instant startOf(UUID user, String purpose) {
    return instant(
        "SELECT max(granted_at) FROM identity.consents WHERE user_id = ? AND purpose = ?",
        user,
        purpose);
  }

  private Instant instant(String sql, Object... values) {
    Timestamp time = database.queryForObject(sql, Timestamp.class, values);
    return time == null ? null : time.toInstant();
  }

  private UUID idOf(String email) {
    return database.queryForObject(
        "SELECT id FROM identity.users WHERE email = ?::citext", UUID.class, email);
  }

  // Signing up by email.

  @Test
  void aNewAccountRecordsTheTermsOfTheMomentTheFormWasSent() {
    Instant before = now();
    assertThat(register(PRIYA, Map.of()).status()).isEqualTo(204);
    Instant sent = now();
    CLOCK.advance(Duration.ofHours(3));

    assertThat(confirm(PRIYA).status()).isEqualTo(204);

    UUID priya = idOf(PRIYA);
    assertThat(records(priya)).containsExactly("TERMS_AND_PRIVACY draft");
    assertThat(startOf(priya, "TERMS_AND_PRIVACY")).isBetween(before, sent);
    assertThat(api.holds(new UserId(priya), ConsentPurpose.TERMS_AND_PRIVACY)).isTrue();
    assertThat(api.holds(new UserId(priya), ConsentPurpose.MARKETING_EMAILS)).isFalse();
  }

  @Test
  void aTickedBoxRecordsOffersWithTheSameStartAndVersion() {
    Instant before = now();
    register(PRIYA, Map.of("marketingEmails", true));
    Instant sent = now();
    CLOCK.advance(Duration.ofHours(3));
    Browser priya = browser();
    assertThat(confirmIn(priya, PRIYA).status()).isEqualTo(204);

    UUID id = idOf(PRIYA);
    assertThat(records(id)).containsExactly("TERMS_AND_PRIVACY draft", "MARKETING_EMAILS draft");
    assertThat(startOf(id, "MARKETING_EMAILS"))
        .isEqualTo(startOf(id, "TERMS_AND_PRIVACY"))
        .isBetween(before, sent);
    assertThat(api.holds(new UserId(id), ConsentPurpose.MARKETING_EMAILS)).isTrue();
    JsonNode standing = readConsents(priya);
    assertThat(standing.path("marketingEmails").path("given").asBoolean()).isTrue();
    assertThat(Instant.parse(standing.path("marketingEmails").path("since").asString()))
        .isEqualTo(startOf(id, "MARKETING_EMAILS"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"false", "missing"})
  void withoutATickNoOffersAreRecorded(String box) {
    register(PRIYA, box.equals("missing") ? Map.of() : Map.of("marketingEmails", false));
    Browser priya = browser();
    confirmIn(priya, PRIYA);

    assertThat(records(idOf(PRIYA))).containsExactly("TERMS_AND_PRIVACY draft");
    JsonNode standing = readConsents(priya);
    assertThat(standing.path("terms").path("version").asString()).isEqualTo("draft");
    assertThat(Instant.parse(standing.path("terms").path("acceptedAt").asString()))
        .isEqualTo(startOf(idOf(PRIYA), "TERMS_AND_PRIVACY"));
    assertThat(standing.path("marketingEmails").toString())
        .isEqualTo("{\"given\":false,\"since\":null}");
  }

  /** The shop never writes down an agreement that the request did not state. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      textBlock =
          """
          missing ; validation_failed ; required
          false   ; validation_failed ; invalid
          null    ; validation_failed ; required
          "true"  ; malformed_body    ;
          1       ; malformed_body    ;
          ""      ; malformed_body    ;
          """)
  void aFormThatDoesNotAgreeMakesNothing(String acceptsTerms, String code, String field) {
    String body =
        acceptsTerms.equals("missing")
            ? "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(PRIYA, PASSWORD)
            : "{\"email\":\"%s\",\"password\":\"%s\",\"acceptsTerms\":%s}"
                .formatted(PRIYA, PASSWORD, acceptsTerms);

    Answer answer = browser().call("POST", "/api/v1/auth/register", body);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    if (field != null) {
      assertThat(answer.body())
          .contains("{\"field\":\"acceptsTerms\",\"code\":\"%s\"}".formatted(field));
    }
    assertThat(INBOX).isEmpty();
    assertThat(database.queryForObject("SELECT count(*) FROM identity.registrations", Integer.class))
        .isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"true\"", "1", "\"\""})
  void aBoxForOffersIsTrueOrFalseAndNothingElse(String marketingEmails) {
    String body =
        "{\"email\":\"%s\",\"password\":\"%s\",\"acceptsTerms\":true,\"marketingEmails\":%s}"
            .formatted(PRIYA, PASSWORD, marketingEmails);

    Answer answer = browser().call("POST", "/api/v1/auth/register", body);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("malformed_body");
    assertThat(INBOX).isEmpty();
  }

  /** Anybody can type somebody else's address, and their ticks must not count for that person. */
  @Test
  void aStrangersFormChangesNothingForAnAccountThatExists() {
    register(PRIYA, Map.of());
    confirm(PRIYA);
    INBOX.clear();
    UUID priya = idOf(PRIYA);
    List<Map<String, Object>> before =
        database.queryForList("SELECT * FROM identity.consents WHERE user_id = ?", priya);

    assertThat(register(PRIYA, Map.of("marketingEmails", true)).status()).isEqualTo(204);

    assertThat(INBOX).singleElement().extracting(Sent::email).isInstanceOf(AlreadyRegisteredEmail.class);
    assertThat(database.queryForList("SELECT * FROM identity.consents WHERE user_id = ?", priya))
        .isEqualTo(before);
    assertThat(database.queryForObject("SELECT count(*) FROM identity.registrations", Integer.class))
        .isZero();
  }

  @Test
  void theChoicesOfTheFormWhoseLinkMakesTheAccountCount() {
    register(PRIYA, Map.of("marketingEmails", true));
    String first = INBOX.getFirst().secret();
    register(PRIYA, Map.of("marketingEmails", false));
    String second = INBOX.getLast().secret();

    assertThat(confirmWith(browser(), second).status()).isEqualTo(204);

    assertThat(records(idOf(PRIYA))).containsExactly("TERMS_AND_PRIVACY draft");
    assertThat(confirmWith(browser(), first).code()).isEqualTo("link_expired");
    assertThat(records(idOf(PRIYA))).containsExactly("TERMS_AND_PRIVACY draft");
  }

  @Test
  void aFormWhoseLinkNobodyOpensLeavesNoRecord() {
    register(PRIYA, Map.of("marketingEmails", true));
    assertThat(
            database.queryForObject(
                "SELECT marketing_emails FROM identity.registrations", Boolean.class))
        .isTrue();
    CLOCK.advance(Duration.ofHours(25));

    assertThat(confirm(PRIYA).code()).isEqualTo("link_expired");

    assertThat(database.queryForObject("SELECT count(*) FROM identity.consents", Integer.class))
        .isZero();
  }

  // Signing up with Google.

  @Test
  void theFirstSignInWithGoogleRecordsTheTermsAndNoOffers() {
    Instant before = now();
    Browser priya = browser();
    withGoogle(priya, PRIYA_AT_GOOGLE, PRIYA);
    Instant after = now();

    UUID id = idOf(PRIYA);
    assertThat(records(id)).containsExactly("TERMS_AND_PRIVACY draft");
    assertThat(startOf(id, "TERMS_AND_PRIVACY")).isBetween(before, after);
    assertThat(readConsents(priya).path("marketingEmails").path("given").asBoolean()).isFalse();

    CLOCK.advance(Duration.ofMinutes(5));
    withGoogle(browser(), PRIYA_AT_GOOGLE, PRIYA);
    assertThat(records(id)).containsExactly("TERMS_AND_PRIVACY draft");
  }

  @Test
  void anAccountThatIsLinkedToGoogleKeepsTheRecordOfItsForm() {
    register(PRIYA, Map.of());
    confirm(PRIYA);
    UUID id = idOf(PRIYA);
    Instant ofTheForm = startOf(id, "TERMS_AND_PRIVACY");
    CLOCK.advance(Duration.ofHours(1));

    // Google handles the emails of this address for its organisation, so the account is linked.
    withGoogle(
        browser(),
        PRIYA_AT_GOOGLE,
        Map.of("email", PRIYA, "email_verified", true, "hd", "example.com"),
        "");

    assertThat(database.queryForObject("SELECT google_subject FROM identity.users", String.class))
        .isEqualTo(PRIYA_AT_GOOGLE);
    assertThat(records(id)).containsExactly("TERMS_AND_PRIVACY draft");
    assertThat(startOf(id, "TERMS_AND_PRIVACY")).isEqualTo(ofTheForm);
  }

  // The marketing choice.

  @Test
  void onePressSaysYesAndOnePressStops() {
    UserId priya = new UserId(addAccount(PRIYA));
    Browser browser = signedIn(PRIYA);

    Instant asked = now();
    assertThat(choose(browser, true).status()).isEqualTo(204);
    assertThat(records(priya.value())).containsExactly("MARKETING_EMAILS draft");
    Instant began = startOf(priya.value(), "MARKETING_EMAILS");
    assertThat(began).isBetween(asked, now());
    assertThat(readConsents(browser).path("marketingEmails").toString())
        .isEqualTo("{\"given\":true,\"since\":\"%s\"}".formatted(began));
    assertThat(api.holds(priya, ConsentPurpose.MARKETING_EMAILS)).isTrue();

    CLOCK.advance(Duration.ofDays(3));
    Instant stopped = now();
    assertThat(choose(browser, false).status()).isEqualTo(204);
    Map<String, Object> row =
        database.queryForMap("SELECT * FROM identity.consents WHERE user_id = ?", priya.value());
    assertThat(((Timestamp) row.get("granted_at")).toInstant()).isEqualTo(began);
    assertThat(row.get("policy_version")).isEqualTo("draft");
    Instant end = ((Timestamp) row.get("withdrawn_at")).toInstant();
    assertThat(end).isBetween(stopped, now());
    assertThat(readConsents(browser).path("marketingEmails").toString())
        .isEqualTo("{\"given\":false,\"since\":\"%s\"}".formatted(end));
    assertThat(api.holds(priya, ConsentPurpose.MARKETING_EMAILS)).isFalse();

    CLOCK.advance(Duration.ofDays(1));
    assertThat(choose(browser, true).status()).isEqualTo(204);
    assertThat(records(priya.value()))
        .containsExactly("MARKETING_EMAILS draft ended", "MARKETING_EMAILS draft");
    assertThat(endOfFirst(priya.value())).isEqualTo(end);
    // The newest record decides, not the first one.
    assertThat(readConsents(browser).path("marketingEmails").path("given").asBoolean()).isTrue();
    assertThat(readConsents(browser).path("marketingEmails").path("since").asText())
        .isEqualTo(startOf(priya.value(), "MARKETING_EMAILS").toString());

    assertThat(auditOf(priya, 3))
        .containsExactly(
            "USER_MARKETING_EMAILS_ALLOWED CUSTOMER",
            "USER_MARKETING_EMAILS_STOPPED CUSTOMER",
            "USER_MARKETING_EMAILS_ALLOWED CUSTOMER");
  }

  @Test
  void aChoiceThatIsSoAlreadyLeavesNoTrace() {
    UserId priya = new UserId(addAccount(PRIYA));
    Browser browser = signedIn(PRIYA);

    assertThat(choose(browser, false).status()).as("who never said yes").isEqualTo(204);
    assertThat(records(priya.value())).isEmpty();

    choose(browser, true);
    Instant began = startOf(priya.value(), "MARKETING_EMAILS");
    CLOCK.advance(Duration.ofMinutes(5));
    assertThat(choose(browser, true).status()).isEqualTo(204);
    assertThat(records(priya.value())).containsExactly("MARKETING_EMAILS draft");
    assertThat(startOf(priya.value(), "MARKETING_EMAILS")).isEqualTo(began);

    choose(browser, false);
    Instant end = endOfFirst(priya.value());
    CLOCK.advance(Duration.ofMinutes(5));
    assertThat(choose(browser, false).status()).isEqualTo(204);
    assertThat(endOfFirst(priya.value())).isEqualTo(end);

    assertThat(auditOf(priya, 2))
        .containsExactly(
            "USER_MARKETING_EMAILS_ALLOWED CUSTOMER", "USER_MARKETING_EMAILS_STOPPED CUSTOMER");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      textBlock =
          """
          {}                ; validation_failed
          {"given":null}    ; validation_failed
          {"given":"yes"}   ; malformed_body
          {"given":"true"}  ; malformed_body
          {"given":1}       ; malformed_body
          not JSON          ; malformed_body
          """)
  void aChoiceIsTrueOrFalse(String body, String code) {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);

    Answer answer = browser.call("PUT", MARKETING, body);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    assertThat(records(priya)).isEmpty();
  }

  @Test
  void nobodyWhoIsNotSignedInReadsOrChoosesAnything() {
    addAccount(PRIYA);

    assertThat(browser().get(CONSENTS).status()).isEqualTo(401);
    assertThat(browser().put(MARKETING, Map.of("given", true)).status()).isEqualTo(401);
    assertThat(database.queryForObject("SELECT count(*) FROM identity.consents", Integer.class))
        .isZero();
  }

  /** Otherwise another website could say yes to offers in the shopper's name. */
  @Test
  void aChoiceWithoutTheTokenIsRefused() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA).withoutCsrfCookie();

    Answer answer = browser.put(MARKETING, Map.of("given", true));

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.code()).isEqualTo("csrf_invalid");
    assertThat(records(priya)).isEmpty();
  }

  @Test
  void eachShopperReadsAndChangesOnlyTheirOwn() {
    UserId priya = new UserId(addAccount(PRIYA));
    UserId rahul = new UserId(addAccount(RAHUL));
    Browser ofPriya = signedIn(PRIYA);
    Browser ofRahul = signedIn(RAHUL);

    choose(ofPriya, true);
    assertThat(readConsents(ofRahul).path("marketingEmails").path("given").asBoolean()).isFalse();
    assertThat(api.holds(rahul, ConsentPurpose.MARKETING_EMAILS)).isFalse();
    assertThat(records(rahul.value())).isEmpty();

    choose(ofRahul, true);
    choose(ofPriya, false);
    assertThat(records(priya.value())).containsExactly("MARKETING_EMAILS draft ended");
    assertThat(records(rahul.value())).containsExactly("MARKETING_EMAILS draft");
    assertThat(api.holds(rahul, ConsentPurpose.MARKETING_EMAILS)).isTrue();
  }

  @Test
  void tenPressesAtOnceWriteOneYes() throws Exception {
    UserId priya = new UserId(addAccount(PRIYA));
    Browser browser = signedIn(PRIYA);

    List<Answer> answers = atOnce(browser, List.of(true, true, true, true, true, true, true, true, true, true));

    assertThat(answers).extracting(Answer::status).containsOnly(204);
    assertThat(records(priya.value())).containsExactly("MARKETING_EMAILS draft");
    assertThat(auditOf(priya, 1)).containsExactly("USER_MARKETING_EMAILS_ALLOWED CUSTOMER");
  }

  @Test
  void yesAndStopAtOnceLeaveAtMostOneThatHolds() throws Exception {
    UserId priya = new UserId(addAccount(PRIYA));
    Browser browser = signedIn(PRIYA);
    var choices = new ArrayList<Boolean>();
    for (int i = 0; i < 10; i++) {
      choices.add(true);
      choices.add(false);
    }

    List<Answer> answers = atOnce(browser, choices);

    assertThat(answers).extracting(Answer::status).containsOnly(204);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM identity.consents WHERE user_id = ? AND withdrawn_at IS NULL",
                Integer.class,
                priya.value()))
        .isLessThanOrEqualTo(1);
  }

  @Test
  void theTwentyFirstChangeInAnHourIsRefused() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    addAccount(RAHUL);
    Browser rahul = signedIn(RAHUL);
    for (int i = 0; i < 20; i++) {
      assertThat(choose(browser, i % 2 == 0).status()).isEqualTo(204);
    }
    List<String> before = records(priya);

    Answer refused = choose(browser, true);

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isNotBlank();
    assertThat(records(priya)).isEqualTo(before);
    // The limit is Priya's own: somebody else still chooses.
    assertThat(choose(rahul, true).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofHours(1));
    assertThat(choose(browser, true).status()).isEqualTo(204);
  }

  /** Stopping offers ends that record alone, and the terms still hold. */
  @Test
  void stoppingOffersLeavesTheTermsAsTheyWere() {
    register(PRIYA, Map.of("marketingEmails", true));
    assertThat(confirm(PRIYA).status()).isEqualTo(204);
    UUID priya = idOf(PRIYA);
    Browser browser = signedIn(PRIYA);

    assertThat(choose(browser, false).status()).isEqualTo(204);

    assertThat(records(priya)).containsExactly("TERMS_AND_PRIVACY draft", "MARKETING_EMAILS draft ended");
    assertThat(api.holds(new UserId(priya), ConsentPurpose.TERMS_AND_PRIVACY)).isTrue();
    assertThat(readConsents(browser).path("terms").isObject()).isTrue();
  }

  /** The page shows the version that the shopper agreed to, and nothing for terms that have ended. */
  @Test
  void theTermsShownAreTheOnesThatHold() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    database.update(
        "INSERT INTO identity.consents (user_id, purpose, policy_version, granted_at)"
            + " VALUES (?, 'TERMS_AND_PRIVACY', '2027-01-15', ?)",
        priya,
        Timestamp.from(now()));

    assertThat(readConsents(browser).path("terms").path("version").asText()).isEqualTo("2027-01-15");

    database.update(
        "UPDATE identity.consents SET withdrawn_at = ? WHERE user_id = ?", Timestamp.from(now()), priya);

    assertThat(readConsents(browser).path("terms").isNull()).isTrue();
  }

  /** A stop that the clock places before its yes, as two requests at the same moment can, still ends it. */
  @Test
  void aStopNeverEndsARecordBeforeItBegan() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    choose(browser, true);
    Instant began = startOf(priya, "MARKETING_EMAILS");

    CLOCK.advance(Duration.ofSeconds(-1));
    try {
      assertThat(choose(browser, false).status()).isEqualTo(204);
    } finally {
      CLOCK.advance(Duration.ofSeconds(1));
    }

    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft ended");
    assertThat(endOfFirst(priya)).isEqualTo(began);
  }

  // The rules of the table.

  /** The one change a record allows is its end. A change that does not end an open record is refused too. */
  @Test
  void aChangeThatDoesNotEndARecordIsRefused() {
    UUID priya = addAccount(PRIYA);
    choose(signedIn(PRIYA), true);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE identity.consents SET withdrawn_at = NULL WHERE user_id = ?", priya))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("a consent changes only once, when it ends");
    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft");
  }

  /** Our code never sends any of this. These rows are the shop's proof, whatever our code does. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '"',
      textBlock =
          """
          consents_purpose_known       ; 'NEWSLETTER'        ; 'draft'          ; now()                  ; NULL
          consents_policy_version_form ; 'MARKETING_EMAILS'  ; ''               ; now()                  ; NULL
          consents_policy_version_form ; 'MARKETING_EMAILS'  ; 'Draft'          ; now()                  ; NULL
          consents_policy_version_form ; 'MARKETING_EMAILS'  ; 'a b'            ; now()                  ; NULL
          consents_policy_version_form ; 'MARKETING_EMAILS'  ; repeat('a', 41)  ; now()                  ; NULL
          consents_ends_after_start    ; 'MARKETING_EMAILS'  ; 'draft'          ; now()                  ; now() - interval '1 second'
          consents_one_open_uq         ; 'TERMS_AND_PRIVACY' ; 'draft'          ; now()                  ; NULL
          """)
  void theDatabaseRefusesARecordThatIsNotTrue(
      String rule, String purpose, String version, String granted, String withdrawn) {
    UUID priya = addAccount(PRIYA);
    database.update(
        "INSERT INTO identity.consents (user_id, purpose, policy_version, granted_at)"
            + " VALUES (?, 'TERMS_AND_PRIVACY', 'draft', now() - interval '1 day')",
        priya);
    String row = String.join(", ", "'" + priya + "'", purpose, version, granted, withdrawn);

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO identity.consents"
                        + " (user_id, purpose, policy_version, granted_at, withdrawn_at) VALUES ("
                        + row
                        + ")"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  /** A trigger names its rule only in a field of the refusal, so its sentence is looked for. */
  @ParameterizedTest
  @ValueSource(strings = {"withdrawn_at = now() + interval '1 hour'", "withdrawn_at = NULL"})
  void anEndedRecordStaysAsItEnded(String change) {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    choose(browser, true);
    choose(browser, false);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE identity.consents SET " + change + " WHERE user_id = ?", priya))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("a consent changes only once, when it ends");
    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft ended");
  }

  /** The shop may write only the end. Everything else of a record is refused before the trigger sees it. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "granted_at = now()",
        "policy_version = 'other'",
        "purpose = 'TERMS_AND_PRIVACY'",
        "user_id = user_id"
      })
  void theShopMayNotChangeWhatARecordSays(String change) {
    UUID priya = addAccount(PRIYA);
    choose(signedIn(PRIYA), true);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE identity.consents SET " + change + " WHERE user_id = ?", priya))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft");
  }

  /**
   * The trigger stands behind the rights, for a login that has more of them. Its rule is tried here by
   * whoever owns the table, inside a transaction that is rolled back.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "granted_at = granted_at - interval '1 hour'",
        "policy_version = 'other'",
        "purpose = 'TERMS_AND_PRIVACY'",
        "user_id = gen_random_uuid()",
        "id = gen_random_uuid()"
      })
  void evenItsOwnerCannotChangeWhatARecordSays(String column) {
    // With the end in the same change, so only the rule of this column can refuse it.
    String change = column + ", withdrawn_at = granted_at";
    UUID priya = addAccount(PRIYA);
    choose(signedIn(PRIYA), true);

    assertThat(
            TableOwner.tries(
                "UPDATE identity.consents SET " + change + " WHERE user_id = '" + priya + "'"))
        .contains("a consent changes only once, when it ends");
    assertThat(TableOwner.tries("UPDATE identity.consents SET withdrawn_at = granted_at WHERE user_id = '" + priya + "'"))
        .as("the one change that is allowed")
        .isEmpty();
    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft");
  }

  @Test
  void theShopMayReadAddAndEndRecordsButNeverDeleteOne() {
    UUID priya = addAccount(PRIYA);
    choose(signedIn(PRIYA), true);
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('identity.consents', right_name)
        """;
    String columns =
        """
        SELECT string_agg(column_name, ' ' ORDER BY column_name)
          FROM information_schema.columns
         WHERE table_schema = 'identity' AND table_name = 'consents'
           AND has_column_privilege('identity.consents', column_name, 'UPDATE')
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("INSERT SELECT");
    assertThat(database.queryForObject(columns, String.class)).isEqualTo("withdrawn_at");
    assertThatThrownBy(() -> database.update("DELETE FROM identity.consents WHERE user_id = ?", priya))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(records(priya)).containsExactly("MARKETING_EMAILS draft");
  }

  @Test
  void anAccountThatIsDeletedTakesOnlyItsOwnRecords() {
    UUID priya = addAccount(PRIYA);
    UUID rahul = addAccount(RAHUL);
    choose(signedIn(PRIYA), true);
    choose(signedIn(RAHUL), true);

    database.update("DELETE FROM identity.users WHERE id = ?", priya);

    assertThat(records(priya)).isEmpty();
    assertThat(records(rahul)).containsExactly("MARKETING_EMAILS draft");
  }

  // Helpers.

  private Answer register(String email, Map<String, ?> more) {
    var form = new HashMap<String, Object>(more);
    form.put("email", email);
    form.put("password", PASSWORD);
    form.put("acceptsTerms", true);
    return browser().post("/api/v1/auth/register", form);
  }

  private Answer confirm(String email) {
    return confirmIn(browser(), email);
  }

  private static Answer confirmIn(Browser browser, String email) {
    assertThat(INBOX).last().extracting(Sent::to).isEqualTo(email);
    return confirmWith(browser, INBOX.getLast().secret());
  }

  private static Answer confirmWith(Browser browser, String secret) {
    return browser.post(
        "/api/v1/auth/verify-email", Map.of("token", secret, "password", PASSWORD));
  }

  private static Answer choose(Browser browser, boolean given) {
    return browser.put(MARKETING, Map.of("given", given));
  }

  private static JsonNode readConsents(Browser browser) {
    Answer answer = browser.get(CONSENTS);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private Instant endOfFirst(UUID user) {
    return instant(
        "SELECT withdrawn_at FROM identity.consents WHERE user_id = ? ORDER BY granted_at LIMIT 1",
        user);
  }

  /** The entries of the audit log about this account, written shortly after each change. */
  private List<String> auditOf(UserId user, int expected) {
    awaitListeners();
    List<String> entries =
        database.queryForList(
            """
            SELECT action || ' ' || actor FROM audit.audit_log
             WHERE subject = ? AND actor_id = ?::uuid ORDER BY happened_at, id
            """,
            String.class,
            user.value().toString(),
            user.value().toString());
    assertThat(entries).hasSize(expected);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM audit.audit_log WHERE subject = ? AND changes <> '[]'::jsonb",
                Integer.class,
                user.value().toString()))
        .as("an entry holds nothing but the action")
        .isZero();
    return entries;
  }

  /** Each from a browser of its own with the same cookies, all at the same moment. */
  private List<Answer> atOnce(Browser signedIn, List<Boolean> choices) throws Exception {
    var start = new CyclicBarrier(choices.size());
    var answers = new ArrayList<Answer>();
    try (var all = Executors.newFixedThreadPool(choices.size())) {
      var running = new ArrayList<Future<Answer>>();
      for (boolean given : choices) {
        Browser browser = browser().withCookiesOf(signedIn);
        running.add(
            all.submit(
                () -> {
                  start.await();
                  return choose(browser, given);
                }));
      }
      for (Future<Answer> answer : running) {
        answers.add(answer.get());
      }
    }
    return answers;
  }

  /** Postgres keeps microseconds. */
  private static Instant now() {
    return CLOCK.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
