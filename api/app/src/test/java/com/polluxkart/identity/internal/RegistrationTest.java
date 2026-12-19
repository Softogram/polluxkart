package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.MovableClock;
import com.polluxkart.identity.api.UserRegistered;
import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

/** How somebody gets an account, from the request of the browser to the rows in the database. */
@IntegrationTest
@Import(RegistrationTest.Shop.class)
@ExtendWith(OutputCaptureExtension.class)
class RegistrationTest {

  private static final String PRIYA = "priya.sharma@example.com";
  private static final String PASSWORD = "monsoon over Pune";
  private static final String OTHER_PASSWORD = "a stranger was here";

  private static final MovableClock CLOCK = new MovableClock();
  private static final List<Sent> INBOX = new CopyOnWriteArrayList<>();
  private static final List<UserRegistered> EVENTS = new CopyOnWriteArrayList<>();
  private static final AtomicInteger HASHED = new AtomicInteger();

  /** An email that the shop asked for. The secret is null when there is no link to confirm in it. */
  private record Sent(String key, String to, Record email) {
    String secret() {
      return email instanceof ConfirmAddressEmail confirm ? confirm.page().split("#")[1] : null;
    }
  }

  private record Answer(int status, String code, String body, String retryAfter) {}

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate database;
  @Autowired private RegistrationCleanup cleanup;

  @BeforeEach
  void startWithNobody() {
    database.update("DELETE FROM identity.users");
    database.update("DELETE FROM identity.registrations");
    database.update("DELETE FROM notification.email_outbox");
    INBOX.clear();
    EVENTS.clear();
    // What an earlier test used up of a limit is forgotten by then.
    CLOCK.advance(Duration.ofDays(2));
  }

  @AfterEach
  void nothingPersonalIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, PRIYA, PASSWORD, OTHER_PASSWORD);
    INBOX.stream()
        .map(Sent::secret)
        .filter(secret -> secret != null)
        .forEach(secret -> Logs.assertNeverMention(output, secret));
  }

  @Test
  void theLinkAndThePasswordTogetherMakeAnAccount(CapturedOutput output) {
    assertThat(register(PRIYA, PASSWORD)).isEqualTo(new Answer(204, null, "", null));

    assertThat(users()).as("nobody has an account before the address is confirmed").isEmpty();
    assertThat(INBOX).singleElement().extracting(Sent::to).isEqualTo(PRIYA);
    assertThat(confirm(onlySecret(), PASSWORD)).isEqualTo(new Answer(204, null, "", null));

    assertThat(users()).containsExactly(PRIYA);
    assertThat(registrations()).isZero();
    UUID id = database.queryForObject("SELECT id FROM identity.users", UUID.class);
    assertThat(EVENTS).extracting(event -> event.userId().value()).containsExactly(id);
    assertThat(Logs.withEvent(output, "account_created"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("userId").asString()).isEqualTo(id.toString()));
  }

  @Test
  void theDatabaseHoldsNeitherThePasswordNorTheLink() {
    register(PRIYA, PASSWORD);

    Map<String, Object> row = database.queryForMap("SELECT * FROM identity.registrations");
    assertThat(row.get("password_hash").toString()).startsWith("{argon2id}$");
    assertThat((byte[]) row.get("token_hash")).hasSize(32);
    for (String table : List.of("identity.registrations", "notification.email_outbox")) {
      assertThat(database.queryForObject("SELECT t::text FROM " + table + " t", String.class))
          .doesNotContain(PASSWORD, onlySecret());
    }
  }

  /** Otherwise the form would tell anybody who shops here. */
  @Test
  void anAddressWithAnAccountGetsTheSameAnswerAndAnotherEmail() {
    haveAnAccount(PRIYA);
    Map<String, Object> before = database.queryForMap("SELECT * FROM identity.users");

    HASHED.set(0);
    Answer known = register(PRIYA, OTHER_PASSWORD);
    assertThat(HASHED).as("without the slow part, the quick answer would tell").hasValue(1);
    Answer unknown = register("rahul@example.com", OTHER_PASSWORD);

    assertThat(known).isEqualTo(unknown);
    assertThat(INBOX.get(0).to()).isEqualTo(PRIYA);
    assertThat(INBOX.get(0).email()).isInstanceOf(AlreadyRegisteredEmail.class);
    assertThat(INBOX.get(1).email()).isInstanceOf(ConfirmAddressEmail.class);
    assertThat(registrations()).as("only of the other address").isEqualTo(1);
    assertThat(database.queryForMap("SELECT * FROM identity.users")).isEqualTo(before);
  }

  @Test
  void capitalsMakeNoDifference() {
    haveAnAccount("Priya.Sharma@Example.com");

    register(PRIYA, PASSWORD);

    assertThat(INBOX).singleElement().extracting(Sent::email).isInstanceOf(AlreadyRegisteredEmail.class);
  }

  @Test
  void aLinkWorksOnce() {
    register(PRIYA, PASSWORD);
    confirm(onlySecret(), PASSWORD);

    assertThat(confirm(onlySecret(), PASSWORD))
        .extracting(Answer::status, Answer::code)
        .containsExactly(409, "link_expired");
    assertThat(users()).containsExactly(PRIYA);
    assertThat(EVENTS).hasSize(1);
  }

  @Test
  void aLinkWorksForADay() {
    register(PRIYA, PASSWORD);
    CLOCK.advance(Duration.ofHours(24));
    assertThat(confirm(onlySecret(), PASSWORD).code()).isEqualTo("link_expired");
    assertThat(users()).isEmpty();

    INBOX.clear();
    register(PRIYA, PASSWORD);
    CLOCK.advance(Duration.ofHours(24).minusSeconds(1));
    assertThat(confirm(onlySecret(), PASSWORD).status()).isEqualTo(204);
  }

  @Test
  void aChangedLinkIsRefused() {
    register(PRIYA, PASSWORD);
    String secret = onlySecret();
    String changed = (secret.startsWith("A") ? "B" : "A") + secret.substring(1);

    assertThat(confirm(changed, PASSWORD).code()).isEqualTo("link_expired");
    assertThat(users()).isEmpty();
  }

  /** The link alone shows only who reads the emails, and not who filled in the form. */
  @Test
  void theLinkWithoutThePasswordIsNotEnough() {
    register(PRIYA, PASSWORD);

    assertThat(confirm(onlySecret(), OTHER_PASSWORD))
        .extracting(Answer::status, Answer::code)
        .containsExactly(400, "wrong_password");
    assertThat(users()).isEmpty();
    assertThat(confirm(onlySecret(), PASSWORD).status()).as("another try").isEqualTo(204);
  }

  /** A stranger who was first, or second, can neither take the account over nor keep Priya from it. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aStrangerWhoEntersTheSameAddressChangesNothing(boolean strangerFirst) {
    register(PRIYA, strangerFirst ? OTHER_PASSWORD : PASSWORD);
    register(PRIYA, strangerFirst ? PASSWORD : OTHER_PASSWORD);
    Sent priyas = INBOX.get(strangerFirst ? 1 : 0);
    Sent strangers = INBOX.get(strangerFirst ? 0 : 1);

    assertThat(confirm(strangers.secret(), PASSWORD).code()).isEqualTo("wrong_password");
    assertThat(confirm(priyas.secret(), PASSWORD).status()).isEqualTo(204);

    assertThat(confirm(strangers.secret(), OTHER_PASSWORD).code()).isEqualTo("link_expired");
    assertThat(users()).containsExactly(PRIYA);
    String hash = database.queryForObject("SELECT password_hash FROM identity.users", String.class);
    assertThat(new Passwords().matches(new Secret(PASSWORD), hash)).isTrue();
  }

  @Test
  void twoLinksOfOneAddressAtTheSameMomentMakeOneAccount() throws Exception {
    for (int round = 0; round < 10; round++) {
      startWithNobody();
      List<Answer> asked = atOnce(() -> register(PRIYA, PASSWORD), () -> register(PRIYA, PASSWORD));
      assertThat(asked).extracting(Answer::status).containsOnly(204);
      assertThat(INBOX).hasSize(2);

      List<Answer> confirmed =
          atOnce(
              () -> confirm(INBOX.get(0).secret(), PASSWORD),
              () -> confirm(INBOX.get(1).secret(), PASSWORD));

      assertThat(confirmed)
          .extracting(Answer::status, Answer::code)
          .containsExactlyInAnyOrder(
              tuple(204, null),
              tuple(409, "link_expired"));
      assertThat(users()).containsExactly(PRIYA);
      assertThat(EVENTS).hasSize(1);
    }
  }

  /** Also when the address has an account, or the limit would tell. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void oneAddressGetsAtMostThreeEmailsAnHour(boolean known) {
    if (known) {
      haveAnAccount(PRIYA);
      CLOCK.advance(Duration.ofHours(1));
    }
    for (String spelling : List.of(PRIYA, "PRIYA.SHARMA@example.com", PRIYA)) {
      assertThat(register(spelling, PASSWORD).status()).isEqualTo(204);
    }

    Answer refused = register(PRIYA, PASSWORD);

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isEqualTo("1200");
    assertThat(INBOX).hasSize(3);
    assertThat(register("rahul@example.com", PASSWORD).status()).isEqualTo(204);
  }

  @Test
  void oneConnectionCanAskForTwentyEmailsAnHour() {
    for (int i = 0; i < 20; i++) {
      assertThat(registerFrom("203.0.113.9", "shopper" + i + "@example.com").status()).isEqualTo(204);
    }

    assertThat(registerFrom("203.0.113.9", PRIYA).code()).isEqualTo("rate_limited");
    assertThat(registerFrom("203.0.113.10", PRIYA).status()).as("somebody else").isEqualTo(204);
  }

  @Test
  void aPasswordCannotBeTriedForEver() {
    register(PRIYA, PASSWORD);
    for (int i = 0; i < 10; i++) {
      assertThat(confirm(onlySecret(), "wrong number " + i).code()).isEqualTo("wrong_password");
    }

    assertThat(confirm(onlySecret(), PASSWORD).code()).isEqualTo("rate_limited");
    CLOCK.advance(Duration.ofMinutes(15));
    assertThat(confirm(onlySecret(), PASSWORD).status()).isEqualTo(204);
  }

  /** Each guess costs us a search, and with a link also 19 MB of memory. */
  @Test
  void oneConnectionCanTryAHundredLinks() {
    for (int i = 0; i < 100; i++) {
      assertThat(confirmFrom("203.0.113.9", "made-up-" + i).code()).isEqualTo("link_expired");
    }

    assertThat(confirmFrom("203.0.113.9", "made-up").code()).isEqualTo("rate_limited");
    assertThat(confirmFrom("203.0.113.10", "made-up").code()).as("somebody else").isEqualTo("link_expired");
  }

  @ParameterizedTest
  @CsvSource({
    "priya.sharma,             monsoon over Pune, validation_failed,   email,    invalid_format",
    "priya.sharma@example,     monsoon over Pune, validation_failed,   email,    invalid_format",
    "'',                       monsoon over Pune, validation_failed,   email,    invalid_format",
    "priya.sharma@example.com, seven77,           validation_failed,   password, invalid_length",
    "priya.sharma@example.com, '          ',      validation_failed,   password, required",
    "priya.sharma@example.com, Password123,       password_too_common, ,         ",
    "priya.sharma@example.com, Priya.Sharma,      password_too_common, ,         "
  })
  void aFormWithAMistakeSendsNothing(
      String email, String password, String code, String field, String fieldCode, CapturedOutput output) {
    Answer answer = register(email, password);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    if (field != null) {
      assertThat(answer.body())
          .contains("{\"field\":\"%s\",\"code\":\"%s\"}".formatted(field, fieldCode));
    }
    assertThat(INBOX).isEmpty();
    assertThat(registrations()).isZero();
    if (!password.isBlank()) {
      Logs.assertNeverMention(output, password);
    }
  }

  /** The longest that is allowed, so that nobody is refused by a rule that the form does not show. */
  @Test
  void aPasswordMayHave128Characters() {
    String longest = "बारिश और चाय ".repeat(10).substring(0, 128);

    assertThat(register(PRIYA, longest).status()).isEqualTo(204);
    assertThat(register(PRIYA, longest + "x").code()).isEqualTo("validation_failed");
    assertThat(confirm(onlySecret(), longest).status()).isEqualTo(204);
  }

  @ParameterizedTest
  @ValueSource(strings = {"register", "verify-email"})
  void anotherWebsiteCannotSendTheForm(String address) {
    var answer =
        RestTestClient.bindToServer()
            .baseUrl("http://127.0.0.1:" + port)
            .build()
            .post()
            .uri("/api/v1/auth/" + address)
            .contentType(MediaType.APPLICATION_JSON)
            .body("{}")
            .exchange()
            .expectBody(String.class)
            .returnResult();

    assertThat(answer.getStatus().value()).isEqualTo(403);
    assertThat(answer.getResponseBody()).contains("csrf_invalid");
  }

  @Test
  void whoNeverOpensTheLinkIsForgotten() {
    register(PRIYA, PASSWORD);
    CLOCK.advance(Duration.ofHours(1));
    register("rahul@example.com", PASSWORD);
    CLOCK.advance(Duration.ofHours(23));

    assertThat(cleanup.run()).isEqualTo(1);

    assertThat(database.queryForList("SELECT email::text FROM identity.registrations", String.class))
        .containsExactly("rahul@example.com");
  }

  private void haveAnAccount(String email) {
    register(email, PASSWORD);
    confirm(onlySecret(), PASSWORD);
    INBOX.clear();
  }

  private static String onlySecret() {
    assertThat(INBOX).hasSize(1);
    return INBOX.getFirst().secret();
  }

  private List<String> users() {
    return database.queryForList("SELECT email::text FROM identity.users", String.class);
  }

  private int registrations() {
    return database.queryForObject("SELECT count(*) FROM identity.registrations", Integer.class);
  }

  private Answer register(String email, String password) {
    return post("register", Map.of("email", email, "password", password), null);
  }

  private Answer registerFrom(String connection, String email) {
    return post("register", Map.of("email", email, "password", PASSWORD), connection);
  }

  private Answer confirm(String secret, String password) {
    return post("verify-email", Map.of("token", secret, "password", password), null);
  }

  private Answer confirmFrom(String connection, String secret) {
    return post("verify-email", Map.of("token", secret, "password", PASSWORD), connection);
  }

  private Answer post(String address, Map<String, String> form, String connection) {
    var request =
        RestTestClient.bindToServer()
            .baseUrl("http://127.0.0.1:" + port)
            .build()
            .post()
            .uri("/api/v1/auth/" + address)
            .header("Cookie", "__Host-XSRF-TOKEN=same-in-both")
            .header("X-XSRF-TOKEN", "same-in-both")
            .contentType(MediaType.APPLICATION_JSON);
    if (connection != null) {
      request = request.header("X-Forwarded-For", connection);
    }
    EntityExchangeResult<String> answer =
        request.body(form).exchange().expectBody(String.class).returnResult();
    String body = answer.getResponseBody() == null ? "" : answer.getResponseBody();
    String code = body.isEmpty() ? null : new JsonMapper().readTree(body).path("code").asString();
    return new Answer(
        answer.getStatus().value(), code, body, answer.getResponseHeaders().getFirst("Retry-After"));
  }

  private static List<Answer> atOnce(
      Supplier<Answer> one, Supplier<Answer> other)
      throws Exception {
    var start = new CyclicBarrier(2);
    var answers = new ArrayList<Answer>();
    try (var two = Executors.newFixedThreadPool(2)) {
      List<Future<Answer>> running =
          List.of(one, other).stream()
              .map(
                  call ->
                      two.submit(
                          () -> {
                            start.await();
                            return call.get();
                          }))
              .toList();
      for (Future<Answer> answer : running) {
        answers.add(answer.get());
      }
    }
    return answers;
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Shop {

    @Bean
    @Primary
    Clock testClock() {
      return CLOCK;
    }

    /** The real thing, and it counts. */
    @Bean
    @Primary
    Passwords countedPasswords() {
      return new Passwords(
          new PasswordEncoder() {
            @Override
            public String encode(CharSequence password) {
              HASHED.incrementAndGet();
              return Passwords.ARGON2ID.encode(password);
            }

            @Override
            public boolean matches(CharSequence password, String hash) {
              return Passwords.ARGON2ID.matches(password, hash);
            }
          });
    }

    /** Passes every email on, and lets the test read it as the shopper would. */
    @Bean
    @Primary
    NotificationApi inbox(@Qualifier("notifications") NotificationApi real) {
      return new NotificationApi() {
        @Override
        public void send(String key, EmailAddress to, ConfirmAddressEmail email) {
          real.send(key, to, email);
          INBOX.add(new Sent(key, to.value(), email));
        }

        @Override
        public void send(String key, EmailAddress to, AlreadyRegisteredEmail email) {
          real.send(key, to, email);
          INBOX.add(new Sent(key, to.value(), email));
        }
      };
    }

    @Bean
    ApplicationListener<PayloadApplicationEvent<UserRegistered>> registered() {
      return event -> EVENTS.add(event.getPayload());
    }
  }
}
