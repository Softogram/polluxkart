package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.GoogleStandIn;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The accounts, as admins see them to help a shopper. The first version's list sent every password,
 * because it took away a field called password while the database called it password_hash. So each test
 * here reads the answer field by field.
 */
class AdminAccountsTest extends IdentityIntegrationTest {

  private static final String USERS = "/api/v1/admin/users";
  private static final String RAHUL = "rahul.verma@example.com";
  private static final String GOOGLE_NUMBER = "google-number-of-rahul-0042";

  @Autowired private People people;

  private Person admin;
  private UUID priya;
  private UUID rahul;

  /** Priya has a password and a name. Rahul only ever signed in with Google. */
  @BeforeEach
  void anAdminAndTwoShoppers() {
    admin = people.admin(port);
    priya = addAccount(PRIYA);
    database.update("UPDATE identity.users SET name = 'Priya Sharma' WHERE id = ?", priya);
    rahul =
        database.queryForObject(
            "INSERT INTO identity.users (email, google_subject, created_at)"
                + " VALUES (?, ?, now()) RETURNING id",
            UUID.class,
            RAHUL,
            GOOGLE_NUMBER);
  }

  @Test
  void anAdminFindsAShopperByAPartOfTheAddressOrTheName() {
    assertThat(emailsOf(search("text=SHARMA"))).containsExactly(PRIYA);
    assertThat(emailsOf(search("text=" + encoded("priya.sharma@")))).containsExactly(PRIYA);
    assertThat(emailsOf(search("text=" + encoded("  Verma  ")))).containsExactly(RAHUL);
    assertThat(emailsOf(search("role=CUSTOMER&text=example.com")))
        .containsExactlyInAnyOrder(PRIYA, RAHUL);

    JsonNode found = search("text=sharma");
    assertThat(found.path("totalItems").asLong()).isOne();
    assertThat(found.path("totalPages").asInt()).isOne();
    JsonNode listed = found.path("items").get(0);
    assertThat(listed.propertyNames())
        .as("a new field needs a reason, and a change of this test")
        .containsExactlyInAnyOrder("id", "email", "name", "role", "status", "joinedAt");
    assertThat(listed.path("id").asString()).isEqualTo(priya.toString());
    assertThat(listed.path("name").asString()).isEqualTo("Priya Sharma");
    assertThat(listed.path("role").asString()).isEqualTo("CUSTOMER");
    assertThat(listed.path("status").asString()).isEqualTo("ACTIVE");
  }

  /** The answer names its fields one by one, so nothing secret can be in it by mistake. */
  @Test
  void noAnswerHoldsASecret() {
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, last_step, created_at)"
            + " VALUES (?, ?, 1, now())",
        admin.id(),
        "the key of the app".getBytes(StandardCharsets.UTF_8));
    signedIn(PRIYA);
    String hash =
        database.queryForObject(
            "SELECT password_hash FROM identity.users WHERE id = ?", String.class, priya);
    String keyInBase64 =
        Base64.getEncoder().encodeToString("the key of the app".getBytes(StandardCharsets.UTF_8));

    var answers = new ArrayList<Answer>();
    answers.add(admin.browser().get(USERS));
    for (UUID id : List.of(priya, rahul, admin.id())) {
      answers.add(admin.browser().get(USERS + "/" + id));
    }

    for (Answer answer : answers) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(200);
      assertThat(answer.body())
          .contains("@example.com")
          .doesNotContain(hash, "argon2", GOOGLE_NUMBER, "the key of the app", keyInBase64)
          .doesNotContainIgnoringCase("hash", "subject", "appKey", "app_key", "secret", "token");
    }
    JsonNode one = json(answers.get(1));
    assertThat(one.propertyNames())
        .containsExactlyInAnyOrder(
            "id",
            "email",
            "name",
            "role",
            "status",
            "joinedAt",
            "signsInWithPassword",
            "signsInWithGoogle",
            "authenticatorSetUp");
    assertThat(one.path("email").asString()).isEqualTo(PRIYA);
  }

  @Test
  void eachAccountSaysHowItsOwnerSignsIn() {
    UUID unready = people.admin(port).id();
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, last_step, created_at)"
            + " VALUES (?, 'set up', 7, now()), (?, 'never used', NULL, now())",
        admin.id(),
        unready);

    assertThat(howSignsIn(priya)).isEqualTo("password true, Google false, app false");
    assertThat(howSignsIn(rahul)).isEqualTo("password false, Google true, app false");
    assertThat(howSignsIn(admin.id())).isEqualTo("password false, Google false, app true");
    assertThat(howSignsIn(unready))
        .as("an app is set up once its first code was entered")
        .isEqualTo("password false, Google false, app false");
    JsonNode priyas = json(admin.browser().get(USERS + "/" + priya));
    assertThat(priyas.path("name").asString()).isEqualTo("Priya Sharma");
    assertThat(json(admin.browser().get(USERS + "/" + rahul)).path("name").isNull()).isTrue();
    assertThat(Instant.parse(priyas.path("joinedAt").asString()))
        .isEqualTo(
            database
                .queryForObject(
                    "SELECT created_at FROM identity.users WHERE id = ?", Timestamp.class, priya)
                .toInstant());
  }

  @Test
  void theNewestComeFirstAPageAtATime() {
    database.update("DELETE FROM identity.users WHERE id <> ?", admin.id());
    var newestFirst = new ArrayList<String>();
    for (int day = 1; day <= 5; day++) {
      String email = "shopper" + day + "@example.com";
      database.update(
          "INSERT INTO identity.users (email, created_at) VALUES (?, ?)",
          email,
          Timestamp.from(Instant.parse("2026-01-0" + day + "T10:00:00Z")));
      newestFirst.addFirst(email);
    }
    // Two at the same moment: the one with the higher id comes first, and the pages never shuffle.
    database.update(
        "INSERT INTO identity.users (email, created_at) VALUES ('twin@example.com', ?)",
        Timestamp.from(Instant.parse("2026-01-03T10:00:00Z")));

    var seen = new ArrayList<String>();
    for (int page = 1; page <= 4; page++) {
      JsonNode found = search("size=2&role=CUSTOMER&page=" + page);
      assertThat(found.path("totalItems").asLong()).isEqualTo(6);
      assertThat(found.path("totalPages").asInt()).isEqualTo(3);
      assertThat(found.path("page").asInt()).isEqualTo(page);
      seen.addAll(emailsOf(found));
    }

    assertThat(seen).hasSize(6).doesNotHaveDuplicates();
    assertThat(seen.subList(0, 2)).containsExactly(newestFirst.get(0), newestFirst.get(1));
    assertThat(seen.indexOf("twin@example.com"))
        .isEqualTo(seen.indexOf("shopper3@example.com") - 1);
    assertThat(emailsOf(search("")))
        .first()
        .as("the admin joined last")
        .isEqualTo(
            database.queryForObject(
                "SELECT email FROM identity.users WHERE id = ?", String.class, admin.id()));
  }

  @Test
  void filtersGoTogether() {
    database.update("UPDATE identity.users SET status = 'DISABLED' WHERE id = ?", rahul);

    assertThat(emailsOf(search("role=CUSTOMER"))).containsExactlyInAnyOrder(PRIYA, RAHUL);
    assertThat(emailsOf(search("status=DISABLED"))).containsExactly(RAHUL);
    assertThat(emailsOf(search("role=CUSTOMER&status=ACTIVE"))).containsExactly(PRIYA);
    assertThat(emailsOf(search("role=ADMIN&status=DISABLED"))).isEmpty();
    assertThat(emailsOf(search("role=ADMIN"))).hasSize(1).doesNotContain(PRIYA, RAHUL);
    assertThat(emailsOf(search("text=rahul&status=ACTIVE"))).isEmpty();
    assertThat(search("text=nobody").path("totalPages").asInt()).isZero();
  }

  /** What an admin types is a value for the database, never a part of the query. */
  @ParameterizedTest
  @ValueSource(strings = {"%", "_", "' OR '1'='1", "\\", "priya%", ".*"})
  void whatIsTypedMeansItself(String typed) {
    assertThat(emailsOf(search("text=" + encoded(typed)))).isEmpty();
  }

  @Test
  void aSignThatMeansSomethingToTheDatabaseIsFoundToo() {
    database.update("UPDATE identity.users SET name = '100% Rahul_V' WHERE id = ?", rahul);

    assertThat(emailsOf(search("text=" + encoded("%")))).containsExactly(RAHUL);
    assertThat(emailsOf(search("text=" + encoded("l_v")))).containsExactly(RAHUL);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"role=OWNER", "status=DELETED", "page=0", "page=10001", "size=0", "size=101"})
  void aWrongFilterIsRefused(String filter) {
    Answer answer = admin.browser().get(USERS + "?" + filter);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
  }

  /** Also when it holds an address, which must not reach the logs. */
  @Test
  void aTextOfMoreThan200LettersIsRefused() {
    String typed = PRIYA + "x".repeat(200 - PRIYA.length());

    assertThat(admin.browser().get(USERS + "?text=" + encoded(typed)).status()).isEqualTo(200);
    assertThat(admin.browser().get(USERS + "?text=" + encoded(typed + "x")).status())
        .isEqualTo(400);
  }

  @Test
  void anAccountThatDoesNotExist() {
    String nobody = USERS + "/" + UUID.randomUUID();

    assertThat(admin.browser().get(nobody).code()).isEqualTo("account_not_found");
    Answer answer = admin.browser().put(nobody + "/status", Map.of("status", "DISABLED"));
    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("account_not_found");
    assertThat(entriesAbout(priya)).isEmpty();
  }

  @Test
  void aDisabledShopperIsSignedOutAtOnceAndCannotSignIn() {
    Browser phone = signedIn(PRIYA);
    Browser laptop = signedIn(PRIYA);

    Answer answer = disable(priya);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    assertThat(phone.get("/api/v1/me").status()).isEqualTo(401);
    assertThat(laptop.get("/api/v1/me").status()).isEqualTo(401);
    assertThat(sessionsOf(priya)).isZero();
    assertThat(signIn(browser(), PRIYA, PASSWORD).code()).isEqualTo("invalid_credentials");
    assertThat(statusOf(priya)).isEqualTo("DISABLED");
    assertThat(entriesAbout(priya))
        .containsExactly("ADMIN " + admin.id() + " USER_DISABLED USER_STATUS ACTIVE->DISABLED");
    assertThat(emailsOf(search("status=DISABLED"))).containsExactly(PRIYA);
    assertThat(statusOf(rahul)).as("and nobody else").isEqualTo("ACTIVE");
  }

  @Test
  void anEnabledShopperSignsInAgainButNoOldDeviceDoes() {
    Browser phone = signedIn(PRIYA);
    disable(priya);
    CLOCK.advance(Duration.ofSeconds(1));

    Answer answer = enable(priya);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    assertThat(statusOf(priya)).isEqualTo("ACTIVE");
    assertThat(phone.get("/api/v1/me").status()).isEqualTo(401);
    assertThat(signIn(browser(), PRIYA, PASSWORD).status()).isEqualTo(204);
    assertThat(entriesAbout(priya))
        .containsExactly(
            "ADMIN " + admin.id() + " USER_DISABLED USER_STATUS ACTIVE->DISABLED",
            "ADMIN " + admin.id() + " USER_ENABLED USER_STATUS DISABLED->ACTIVE");
  }

  /** Neither Google nor a link by email opens a disabled account, and both open it once it is enabled. */
  @Test
  void aDisabledAccountHasNoOtherWayIn() {
    disable(rahul);
    disable(priya);

    assertThat(isSignedIn(withGoogle(GOOGLE_NUMBER, RAHUL))).isFalse();
    askForANewPassword(PRIYA);
    assertThat(INBOX).isEmpty();

    enable(rahul);
    enable(priya);
    assertThat(isSignedIn(withGoogle(GOOGLE_NUMBER, RAHUL))).isTrue();
    askForANewPassword(PRIYA);
    assertThat(INBOX).extracting(Sent::to).containsExactly(PRIYA);
  }

  /** A save that changes nothing leaves no trace. */
  @Test
  void aChangeToWhatItIsAlreadyWritesNothing() {
    Browser phone = signedIn(PRIYA);

    assertThat(enable(priya).status()).isEqualTo(204);
    assertThat(phone.get("/api/v1/me").status()).isEqualTo(200);
    assertThat(entriesAbout(priya)).isEmpty();

    disable(priya);
    assertThat(disable(priya).status()).isEqualTo(204);
    assertThat(entriesAbout(priya)).hasSize(1);
  }

  @Test
  void twoAdminsAtTheSameMomentWriteOneEntry() throws Exception {
    Browser other = people.admin(port).browser();
    for (String status : List.of("DISABLED", "ACTIVE", "DISABLED")) {
      var path = USERS + "/" + priya + "/status";

      List<Answer> answers =
          Browser.atOnce(
              () -> admin.browser().put(path, Map.of("status", status)),
              () -> other.put(path, Map.of("status", status)));

      assertThat(answers).extracting(Answer::status).containsOnly(204);
      assertThat(statusOf(priya)).isEqualTo(status);
    }
    assertThat(entriesAbout(priya))
        .as("one entry for each change, whoever was faster")
        .hasSize(3);
  }

  /** An admin's account is changed on the server, so one stolen session cannot shut the others out. */
  @Test
  void anAdminsAccountIsLeftAlone() {
    Person other = people.admin(port);

    for (UUID target : List.of(other.id(), admin.id())) {
      Answer answer = disable(target);

      assertThat(answer.status()).isEqualTo(409);
      assertThat(answer.code()).isEqualTo("account_is_admin");
      assertThat(statusOf(target)).isEqualTo("ACTIVE");
      assertThat(entriesAbout(target)).isEmpty();
    }
    assertThat(other.browser().get("/api/v1/me").status()).isEqualTo(200);
    assertThat(admin.browser().get("/api/v1/me").status()).isEqualTo(200);
  }

  @Test
  void aStatusThatDoesNotExistIsRefused() {
    var nothing = new HashMap<String, Object>();
    nothing.put("status", null);

    List<Map<String, ?>> bodies = List.of(Map.of(), Map.of("status", "DELETED"), nothing);
    for (Map<String, ?> body : bodies) {
      Answer answer = admin.browser().put(USERS + "/" + priya + "/status", body);

      assertThat(answer.status()).as("%s", body).isEqualTo(400);
    }
    assertThat(statusOf(priya)).isEqualTo("ACTIVE");
  }

  /** Every address of an admin is also in WhoMayCallWhatTest. These name people, so once more. */
  @Test
  void aShopperSeesNoAccount() {
    Browser shopper = signedIn(PRIYA);
    Browser stranger = browser();

    for (Browser visitor : List.of(shopper, stranger)) {
      int refused = visitor == shopper ? 403 : 401;
      assertThat(visitor.get(USERS).status()).isEqualTo(refused);
      assertThat(visitor.get(USERS + "/" + rahul).status()).isEqualTo(refused);
      assertThat(visitor.put(USERS + "/" + rahul + "/status", Map.of("status", "DISABLED")).status())
          .isEqualTo(refused);
    }
    assertThat(statusOf(rahul)).isEqualTo("ACTIVE");
  }

  private static final JsonMapper JSON = JsonMapper.shared();

  private Browser withGoogle(String subject, String email) {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");
    var back =
        GoogleStandIn.signIn(
            browser.pageOfLastAnswer(), subject, Map.of("email", email, "email_verified", true));
    browser.get(back.getRawPath() + "?" + back.getRawQuery());
    return browser;
  }

  private void askForANewPassword(String email) {
    assertThat(browser().post("/api/v1/auth/password-reset/request", Map.of("email", email)).status())
        .isEqualTo(204);
    awaitListeners();
  }

  private Answer disable(UUID id) {
    return admin.browser().put(USERS + "/" + id + "/status", Map.of("status", "DISABLED"));
  }

  private Answer enable(UUID id) {
    return admin.browser().put(USERS + "/" + id + "/status", Map.of("status", "ACTIVE"));
  }

  private JsonNode search(String filters) {
    Answer answer = admin.browser().get(USERS + (filters.isEmpty() ? "" : "?" + filters));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return json(answer);
  }

  private String howSignsIn(UUID id) {
    JsonNode account = json(admin.browser().get(USERS + "/" + id));
    return "password %s, Google %s, app %s"
        .formatted(
            account.path("signsInWithPassword").asBoolean(),
            account.path("signsInWithGoogle").asBoolean(),
            account.path("authenticatorSetUp").asBoolean());
  }

  private static List<String> emailsOf(JsonNode found) {
    var emails = new ArrayList<String>();
    found.path("items").forEach(item -> emails.add(item.path("email").asString()));
    return emails;
  }

  private static JsonNode json(Answer answer) {
    return JSON.readTree(answer.body());
  }

  private static String encoded(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }

  private String statusOf(UUID id) {
    return database.queryForObject(
        "SELECT status FROM identity.users WHERE id = ?", String.class, id);
  }

  private int sessionsOf(UUID id) {
    return database.queryForObject(
        "SELECT count(*) FROM identity.user_sessions WHERE user_id = ?", Integer.class, id);
  }

  /** Such as {@code ADMIN <id> USER_DISABLED USER_STATUS ACTIVE->DISABLED}, oldest first. */
  private List<String> entriesAbout(UUID subject) {
    awaitListeners();
    return database.queryForList(
        """
        SELECT concat_ws(' ', actor, actor_id, action,
                         change ->> 'field', (change ->> 'before') || '->' || (change ->> 'after'))
          FROM audit.audit_log
          LEFT JOIN LATERAL jsonb_array_elements(changes) change ON true
         WHERE subject = ?
         ORDER BY happened_at, id
        """,
        String.class,
        subject.toString());
  }
}
