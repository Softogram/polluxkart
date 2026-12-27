package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.GoogleStandIn;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.MovableClock;
import com.polluxkart.identity.api.UserRegistered;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The whole program, with a clock that a test moves and an inbox that it reads. The tests of identity share
 * one start of it, and each begins without accounts. After every test, the logs are searched for what must
 * never be in them.
 */
@IntegrationTest
@Import(IdentityIntegrationTest.Shop.class)
@ExtendWith(OutputCaptureExtension.class)
abstract class IdentityIntegrationTest {

  static final String PRIYA = "priya.sharma@example.com";
  static final String PASSWORD = "monsoon over Pune";
  static final String OTHER_PASSWORD = "a stranger was here";

  static final MovableClock CLOCK = new MovableClock();
  static final List<Sent> INBOX = new CopyOnWriteArrayList<>();
  static final List<UserRegistered> EVENTS = new CopyOnWriteArrayList<>();

  /**
   * Counts the slow work on passwords. Where it is left out, the quick answer tells a stranger something,
   * and a test that measures the time would fail now and then for no reason.
   */
  static final AtomicInteger SLOW_WORK = new AtomicInteger();

  private static final String HASH = new Passwords().hash(new Secret(PASSWORD));

  /** Whoever holds this keeps the shop from writing emails. */
  static final ReentrantLock POST_OFFICE = new ReentrantLock();

  /** An email that the shop asked for. The secret is null when there is none in it. */
  record Sent(String key, String to, Record email) {
    String secret() {
      String page =
          switch (email) {
            case ConfirmAddressEmail confirm -> confirm.page();
            case ResetPasswordEmail reset -> reset.page();
            default -> null;
          };
      return page == null ? null : page.split("#")[1];
    }
  }

  @DynamicPropertySource
  static void useTheStandInForGoogle(DynamicPropertyRegistry settings) {
    String google = GoogleStandIn.of("google");
    settings.add("polluxkart.google.sign-in-page", () -> google + "/authorize");
    settings.add("polluxkart.google.token-address", () -> google + "/token");
    settings.add("polluxkart.google.key-address", () -> google + "/jwks");
    settings.add("polluxkart.google.issuer", () -> google);
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate database;

  /** Tests of races open two at the same moment. */
  private final List<Browser> browsers = new CopyOnWriteArrayList<>();

  @BeforeEach
  void startWithNobody() {
    database.update("DELETE FROM identity.users");
    database.update("DELETE FROM identity.registrations");
    database.update("DELETE FROM notification.email_outbox");
    INBOX.clear();
    EVENTS.clear();
    SLOW_WORK.set(0);
    // What an earlier test used up of a limit is forgotten by then.
    CLOCK.advance(Duration.ofDays(2));
  }

  @AfterEach
  void nothingPersonalIsInTheLogs(CapturedOutput output) {
    awaitListeners();
    Logs.assertNeverMention(output, PRIYA, PASSWORD, OTHER_PASSWORD);
    INBOX.stream()
        .map(Sent::secret)
        .filter(secret -> secret != null)
        .forEach(secret -> Logs.assertNeverMention(output, secret));
    browsers.stream()
        .map(Browser::session)
        // Shorter ones are the made-up cookies of a test.
        .filter(session -> session.length() == 43)
        .forEach(session -> Logs.assertNeverMention(output, session));
  }

  /** Waits for what the shop does after an answer, such as writing an email. */
  void awaitListeners() {
    await()
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE (listener_id LIKE 'identity.%' OR listener_id = 'audit.write')
                       AND status NOT IN ('COMPLETED', 'FAILED', 'ABANDONED')
                    """,
                    Boolean.class));
  }

  Browser browser() {
    return browserFrom(null);
  }

  /** At an internet connection with this address, and so with limits. */
  Browser browserFrom(String connection) {
    var browser = new Browser(port, connection);
    browsers.add(browser);
    return browser;
  }

  /** Writes the account down directly, with {@link #PASSWORD}. */
  UUID addAccount(String email) {
    return database.queryForObject(
        "INSERT INTO identity.users (email, password_hash, created_at) VALUES (?, ?, now()) RETURNING id",
        UUID.class,
        email,
        HASH);
  }

  Browser signedIn(String email) {
    Browser browser = browser();
    assertThat(signIn(browser, email, PASSWORD).status()).isEqualTo(204);
    return browser;
  }

  static Answer signIn(Browser browser, String email, String password) {
    return browser.post("/api/v1/auth/login", Map.of("email", email, "password", password));
  }

  static boolean isSignedIn(Browser browser) {
    return browser.get("/api/v1/me").status() == 200;
  }

  static Map<String, ?> confirmed(String email) {
    return Map.of("email", email, "email_verified", true);
  }

  static String withGoogle(Browser browser, String subject, String email) {
    return withGoogle(browser, subject, confirmed(email), "");
  }

  /** The whole way, and returns the page where it ends. */
  static String withGoogle(Browser browser, String subject, Map<String, ?> claims, String next) {
    String wish = next.isEmpty() ? "" : "?next=" + URLEncoder.encode(next, StandardCharsets.UTF_8);
    assertThat(browser.get("/api/v1/auth/google/start" + wish).status()).isEqualTo(302);
    comeBack(browser, GoogleStandIn.signIn(browser.pageOfLastAnswer(), subject, claims));
    return browser.pageOfLastAnswer();
  }

  static void comeBack(Browser browser, URI back) {
    assertThat(browser.get(back.getRawPath() + "?" + back.getRawQuery()).status()).isEqualTo(302);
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
    Passwords passwordsThatCount() {
      return new Passwords(
          new PasswordEncoder() {
            @Override
            public String encode(CharSequence password) {
              SLOW_WORK.incrementAndGet();
              return Passwords.ARGON2ID.encode(password);
            }

            @Override
            public boolean matches(CharSequence password, String hash) {
              SLOW_WORK.incrementAndGet();
              return Passwords.ARGON2ID.matches(password, hash);
            }
          });
    }

    /** Passes every email on, and lets the test read it as the shopper would. */
    @Bean
    @Primary
    NotificationApi inbox(@Qualifier("notifications") NotificationApi real) {
      return (NotificationApi)
          Proxy.newProxyInstance(
              NotificationApi.class.getClassLoader(),
              new Class<?>[] {NotificationApi.class},
              (proxy, method, values) -> {
                if (!method.getName().equals("send")) {
                  return method.invoke(real, values);
                }
                if (!POST_OFFICE.tryLock(5, TimeUnit.SECONDS)) {
                  throw new IllegalStateException("the post office is closed");
                }
                try {
                  method.invoke(real, values);
                  INBOX.add(
                      new Sent(
                          (String) values[0], ((EmailAddress) values[1]).value(), (Record) values[2]));
                } finally {
                  POST_OFFICE.unlock();
                }
                return null;
              });
    }

    @Bean
    ApplicationListener<PayloadApplicationEvent<UserRegistered>> registered() {
      return event -> EVENTS.add(event.getPayload());
    }
  }
}
