package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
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
import java.util.concurrent.atomic.AtomicInteger;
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

  /** An email that the shop asked for. The secret is null when there is no link to confirm in it. */
  record Sent(String key, String to, Record email) {
    String secret() {
      return email instanceof ConfirmAddressEmail confirm ? confirm.page().split("#")[1] : null;
    }
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate database;

  private final List<Browser> browsers = new ArrayList<>();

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
