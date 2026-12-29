package com.polluxkart.identity.internal;

import static com.polluxkart.cart.Store.ITEMS;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.cart.Store;
import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.identity.api.AuthenticatorSetUp;
import com.polluxkart.identity.api.DataExported;
import com.polluxkart.identity.api.PasswordChanged;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.invoice.OrderToInvoice;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.AccountDeletedEmail;
import com.polluxkart.order.Checkout;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * A shopper deletes their account (#167), asked for as the website asks. What the shopper's orders say to it is
 * tested in {@code LeavingShoppersTest}. The ids are those of docs/design/test/issue-167-account-deletion.md.
 */
class AccountDeletionTest extends IdentityIntegrationTest {

  private static final String DELETION = "/api/v1/me/deletion";
  private static final String RAHUL = "rahul.verma.made.up@gmail.com";
  private static final String GOOGLE_NUMBER = "118167000000000000167";

  /** Words that no other test writes, so that the whole database can be searched for them. */
  private static final String NAME = "Meenakshi Sundaresan-Gokhale";
  private static final String PHONE = "9167016701";
  private static final String HOME = "Cottage 167, Behind the Banyan";

  private static final String PINCODE = "167167";

  @Autowired private People people;
  @Autowired private Sessions sessions;
  @Autowired private AccountDeletionApi deletion;
  @Autowired private ShoppersApi shoppers;
  @Autowired private InvoiceApi invoices;
  @Autowired private Users users;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private List<Job> jobs;

  @BeforeEach
  void nobodyIsOnTheListOfStoppedAddresses() {
    database.update("DELETE FROM notification.email_suppressions");
    // The test classes share the database, and many leave failed events behind. The job event_retry hands on
    // 50 at once, the oldest first, so D9's would wait behind them; and those that it gives up are ABANDONED,
    // which awaitEveryListener waits for in vain. Both failed when this class ran late (full check of #152).
    database.update("DELETE FROM platform.event_publication");
  }

  @AfterEach
  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
    Areas.asANewShopHasThem(database);
  }

  // The account goes, and the papers stay

  /** D1: a shopper with something in every table. The whole database is searched before and after. */
  @Test
  void everythingOfTheShopperGoesAndThePapersOfTheirOrderStayAsTheyAre(CapturedOutput output) {
    Browser admin = people.admin(port).browser();
    var store = new Store(admin, database);
    String sku = store.phone("Galaxy A56").getFirst();
    store.receive(sku, 20);
    String product = store.productOf(sku, database);
    directory.importDirectory(Areas.file(PINCODE + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        new UserId(UUID.randomUUID()),
        Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true),
        AreaPlace.FIRST);
    UUID priya = addAccount(PRIYA);
    Browser phone = signedIn(PRIYA);
    Browser laptop = signedIn(PRIYA);
    assertThat(phone.put("/api/v1/me/name", Map.of("name", NAME)).status()).isEqualTo(204);
    String home = homeOf(phone);
    assertThat(phone.put("/api/v1/me/consents/marketing-emails", Map.of("given", true)).status()).isEqualTo(204);
    addKeyForCodes(priya);
    // An order that ended, with its invoice and its credit note.
    order(phone, sku, home);
    OrderId order = new OrderId(theOrderOf(priya));
    String number = database.queryForObject("SELECT number FROM orders.orders WHERE id = ?", String.class, order.value());
    TaxSettingsPage.complete(admin);
    invoices.issue(OrderToInvoice.asked(database, order));
    invoices.issueCreditNote(order, CreditNoteReason.SENT_BACK);
    await()
        .untilAsserted(
            () -> {
              assertThat(OrderToInvoice.pdfEventOf(database, order)).isEqualTo("COMPLETED");
              assertThat(OrderToInvoice.creditNotePdfEventOf(database, order)).isEqualTo("COMPLETED");
            });
    assertThat(
            phone
                .postOnce(
                    "/api/v1/orders/" + number + "/cancellation", UUID.randomUUID().toString(), Map.of("from", "CONFIRMED"))
                .status())
        .isEqualTo(200);
    awaitEveryListener();
    // A cart and a wishlist with something in them, and two links by email that nobody opened.
    assertThat(phone.post(ITEMS, Map.of("sku", sku, "quantity", 2)).status()).isEqualTo(200);
    assertThat(phone.post("/api/v1/wishlist/items", Map.of("product", product)).status()).isEqualTo(200);
    assertThat(browser().post("/api/v1/auth/password-reset/request", Map.of("email", PRIYA)).status()).isEqualTo(204);
    awaitListeners();
    String link = INBOX.stream().map(Sent::secret).filter(secret -> secret != null).findFirst().orElseThrow();
    // Somebody else, who has all of it too and stays, and a guest.
    UUID rahul = addAccount(RAHUL);
    Browser rahuls = signedIn(RAHUL);
    Map<String, Object> elsewhere = home();
    elsewhere.putAll(Map.of("name", "Rahul Verma", "phone", "9200000167", "line1", "House 2, near the Lake"));
    assertThat(rahuls.post("/api/v1/me/addresses", elsewhere).status()).isEqualTo(201);
    assertThat(rahuls.put("/api/v1/me/consents/marketing-emails", Map.of("given", true)).status()).isEqualTo(204);
    addKeyForCodes(rahul);
    assertThat(browser().post("/api/v1/auth/password-reset/request", Map.of("email", RAHUL)).status()).isEqualTo(204);
    awaitListeners();
    assertThat(rahuls.post(ITEMS, Map.of("sku", sku, "quantity", 1)).status()).isEqualTo(200);
    assertThat(rahuls.post("/api/v1/wishlist/items", Map.of("product", product)).status()).isEqualTo(200);
    Browser guest = browser();
    assertThat(guest.post(ITEMS, Map.of("sku", sku, "quantity", 3)).status()).isEqualTo(200);
    // A published review of each, under the names they chose (#160), as review and #161's admin write them.
    reviewed(priya, order.value(), sku, product, NAME);
    reviewed(rahul, UUID.randomUUID(), sku, product, "Rahul V");

    assertThat(tablesWith(PRIYA)).as("the search finds what is there").contains("identity.users");
    assertThat(tablesWith(NAME))
        .contains("identity.users", "identity.addresses", "orders.orders", "invoice.invoices", "review.reviews");
    assertThat(rowsThatName(rahul))
        .as("he has something in every table that a deletion empties")
        .containsKeys(
            "identity.user_sessions",
            "identity.password_resets",
            "identity.authenticators",
            "identity.addresses",
            "identity.consents");
    List<String> rahulsBefore = everythingOf(rahul);
    String orderBefore = everythingOfTheOrder(order);
    String invoiceBefore = everythingOfTheInvoice(order);
    byte[] pdfBefore = pdfOf(order);
    int refusalsBefore = INBOX.size();
    CLOCK.advance(Duration.ofMinutes(1));

    Answer answer = delete(phone, PASSWORD);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    assertThat(phone.cookiesOfLastAnswer())
        .as("the same cookie as signing out sets")
        .singleElement()
        .asString()
        .startsWith("__Host-pk_session=;")
        .contains("Max-Age=0", "Path=/", "Secure", "HttpOnly", "SameSite=Lax");
    assertThat(isSignedIn(laptop)).as("every browser is signed out at once").isFalse();
    assertThat(isSignedIn(browser().with(laptop.session()))).isFalse();
    awaitEveryListener();

    // The row stays with its number and its dates, and says nothing about anybody.
    Map<String, Object> row = database.queryForMap("SELECT * FROM identity.users WHERE id = ?", priya);
    assertThat(row)
        .containsEntry("status", "DELETED")
        .containsEntry("role", "CUSTOMER")
        .containsEntry("deleted_at", Timestamp.from(CLOCK.instant().truncatedTo(ChronoUnit.MICROS)));
    row.keySet().removeAll(List.of("id", "status", "role", "created_at", "deleted_at"));
    assertThat(row.values()).as("%s", row).containsOnlyNulls();

    assertThat(tablesWith(PRIYA)).as("the email address, anywhere in the database").isEmpty();
    for (String personal : List.of(NAME, PHONE, HOME)) {
      assertThat(tablesWith(personal))
          .as("only the order and its papers, which the law wants kept")
          .isNotEmpty()
          .allMatch(table -> table.startsWith("orders.") || table.startsWith("invoice."));
    }
    assertThat(rowsThatName(priya))
        .as("what still holds the number of the account")
        .containsOnlyKeys("identity.data_requests");
    assertThat(cartsOf(priya)).isZero();
    assertThat(wishlistsOf(priya)).isZero();
    assertThat(reviewRowsOf(priya)).as("her reviews and what she received").isZero();
    assertThat(pageNewsOf(product)).as("the page that showed her review hears of it").isOne();

    // The order, its history, its invoice and its credit note are the same, to the last byte.
    assertThat(everythingOfTheOrder(order)).isEqualTo(orderBefore);
    assertThat(everythingOfTheInvoice(order)).isEqualTo(invoiceBefore);
    assertThat(pdfOf(order)).isEqualTo(pdfBefore);
    assertThat(admin.get("/api/v1/admin/orders/" + number).status()).isEqualTo(200);

    // Nobody can come in any more, by any door.
    assertThat(signIn(browser(), PRIYA, PASSWORD).code()).isEqualTo("invalid_credentials");
    assertThat(
            browser().post("/api/v1/auth/password-reset/confirm", Map.of("token", link, "password", OTHER_PASSWORD)).code())
        .isEqualTo("link_expired");

    // The proof that it was asked and done, one entry in the history of changes, and one last email.
    assertThat(requestsOf(priya)).containsExactly("DELETE DONE");
    assertThat(auditOf(priya)).containsExactly("CUSTOMER " + priya + " USER_DELETED");
    assertThat(INBOX.subList(refusalsBefore, INBOX.size()))
        .containsExactly(
            new Sent("identity.account_deleted/" + priya, PRIYA, new AccountDeletedEmail(CLOCK.instant())));
    assertThat(Logs.withEvent(output, "account_deleted"))
        .singleElement()
        .satisfies(line -> assertThat(line.toString()).contains(priya.toString()));
    Logs.assertNeverMention(output, NAME, PHONE, HOME);

    // Rahul and the guest have what they had, to the last row.
    assertThat(everythingOf(rahul)).isEqualTo(rahulsBefore);
    assertThat(isSignedIn(rahuls)).isTrue();
    assertThat(cartsOf(rahul)).isOne();
    assertThat(wishlistsOf(rahul)).isOne();
    assertThat(reviewRowsOf(rahul)).as("his review and his purchase").isEqualTo(2);
    assertThat(guest.get("/api/v1/cart").body()).contains(sku);
  }

  /** D2: a new account of the same address begins empty, and reaches nothing of the old one. */
  @Test
  void theSameAddressBeginsAgainWithNothing() {
    UUID old = addAccount(PRIYA);
    Browser before = signedIn(PRIYA);
    homeOf(before);
    assertThat(delete(before, PASSWORD).status()).isEqualTo(204);

    UUID second = addAccount(PRIYA);
    Browser after = signedIn(PRIYA);

    assertThat(second).isNotEqualTo(old);
    assertThat(after.get("/api/v1/me/addresses").body()).doesNotContain(HOME);
    assertThat(JSON(after.get(DELETION)).required("orders").size()).isZero();
    assertThat(isSignedIn(before)).isFalse();
    assertThat(delete(after, PASSWORD).status()).as("and it can go too").isEqualTo(204);
    assertThat(database.queryForObject("SELECT count(*) FROM identity.users WHERE status = 'DELETED'", Integer.class))
        .isEqualTo(2);
  }

  // Showing that it is they

  /** D3: without the right password nothing happens, and guesses here count with those of the password page. */
  @Test
  void theWrongPasswordDeletesNothing() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    assertThat(JSON(browser.get(DELETION)).required("confirmWith").asString()).isEqualTo("PASSWORD");

    assertRefused(delete(browser, OTHER_PASSWORD), 400, "wrong_current_password");
    assertRefused(delete(browser, null), 400, "wrong_current_password");
    assertRefused(delete(browser, "  "), 400, "wrong_current_password");
    assertRefused(browser.post(DELETION, Map.of()), 400, "wrong_current_password");
    assertRefused(delete(browser, "a".repeat(Passwords.LONGEST)), 400, "wrong_current_password");
    assertRefused(delete(browser, "a".repeat(Passwords.LONGEST + 1)), 400, "validation_failed");
    assertRefused(browser.call("POST", DELETION, "no json"), 400, "malformed_body");
    assertUntouched(priya, browser);

    // Five guesses so far, and five more at the page for a new password.
    for (int guess = 0; guess < 5; guess++) {
      assertRefused(
          browser.post(
              "/api/v1/me/password", Map.of("currentPassword", OTHER_PASSWORD, "password", "a new one for me")),
          400,
          "wrong_current_password");
    }
    Answer tooMany = delete(browser, PASSWORD);
    assertRefused(tooMany, 429, "rate_limited");
    assertThat(tooMany.retryAfter()).isNotNull();
    assertUntouched(priya, browser);

    CLOCK.advance(Duration.ofMinutes(16));
    assertThat(delete(browser, PASSWORD).status()).isEqualTo(204);
  }

  /** D4: an account that only uses Google has no password, so it needs a sign-in that is fresh. */
  @Test
  void whoeverOnlyUsesGoogleSignsInAgainFirst() {
    Browser browser = browser();
    withGoogle(browser, GOOGLE_NUMBER, RAHUL);
    UUID rahul = idOfAccount(RAHUL);
    assertThat(JSON(browser.get(DELETION)).required("confirmWith").asString()).isEqualTo("NOTHING_MORE");

    CLOCK.advance(Duration.ofMinutes(10));
    assertThat(JSON(browser.get(DELETION)).required("confirmWith").asString()).isEqualTo("SIGN_IN_AGAIN");
    assertRefused(delete(browser, null), 409, "sign_in_again");
    assertRefused(delete(browser, PASSWORD), 409, "sign_in_again");
    assertUntouched(rahul, browser);

    assertThat(withGoogle(browser, GOOGLE_NUMBER, RAHUL)).isNotBlank();
    CLOCK.advance(Duration.ofMinutes(10).minusSeconds(1));
    assertThat(delete(browser, null).status()).isEqualTo(204);
    awaitListeners();
    assertThat(INBOX).extracting(Sent::key).containsExactly("identity.account_deleted/" + rahul);

    // Google's number for the person is gone too: the same person begins a new, empty account.
    withGoogle(browser, GOOGLE_NUMBER, RAHUL);
    assertThat(idOfAccount(RAHUL)).isNotEqualTo(rahul);
    assertThat(isSignedIn(browser)).isTrue();
  }

  /** D5: an admin's account holds the codes and names the entries of the audit log. */
  @Test
  void anAdminCannotDeleteTheirAccount() {
    var admin = people.admin(port);

    assertRefused(admin.browser().get(DELETION), 409, "account_is_admin");
    assertRefused(delete(admin.browser(), null), 409, "account_is_admin");
    assertThatThrownBy(() -> deletion.delete(new UserId(admin.id()))).hasMessageContaining("admin");
    assertUntouched(admin.id(), admin.browser());

    // Somebody at the server took the right away, and then it goes like any other.
    database.update("UPDATE identity.users SET role = 'CUSTOMER' WHERE id = ?", admin.id());
    assertThat(delete(people.anotherDevice(admin, port), null).status()).isEqualTo(204);
    assertThat(statusOf(admin.id())).isEqualTo("DELETED");
  }

  /** D6: without a session, or from another website, nothing happens. */
  @Test
  void nobodyDeletesAnAccountFromOutside() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);

    assertRefused(browser().get(DELETION), 401, "unauthenticated");
    assertRefused(delete(browser(), PASSWORD), 401, "unauthenticated");
    assertRefused(
        browser().with(browser.session()).withoutCsrfCookie().post(DELETION, Map.of("currentPassword", PASSWORD)),
        403,
        "csrf_invalid");
    assertUntouched(priya, browser);
  }

  // Twice, late and at the same moment

  /** D7: ten browsers of one shopper press at the same moment, and it is done once. */
  @Test
  void tenAtOnceDeleteItOnce() throws Exception {
    for (int round = 0; round < 3; round++) {
      INBOX.clear();
      UUID account = database.queryForObject(
          "INSERT INTO identity.users (email, created_at) VALUES (?, now()) RETURNING id",
          UUID.class,
          "ten.at.once." + round + "@example.com");
      var devices = new ArrayList<Supplier<Answer>>();
      for (int i = 0; i < 10; i++) {
        Browser device = new Browser(port).with(sessions.start(new UserId(account), null, false).value());
        devices.add(() -> delete(device, null));
      }

      List<Answer> answers = atOnce(devices);

      assertThat(answers).filteredOn(answer -> answer.status() == 204).as("round %d", round).isNotEmpty();
      assertThat(answers)
          .filteredOn(answer -> answer.status() != 204)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(401);
                assertThat(answer.code()).isIn("unauthenticated", "account_deleted");
              });
      awaitEveryListener();
      assertThat(requestsOf(account)).containsExactly("DELETE DONE");
      assertThat(auditOf(account)).hasSize(1);
      assertThat(INBOX).extracting(Sent::key).containsExactly("identity.account_deleted/" + account);
    }
  }

  /** D8: the event comes a second time, as it may, and once more long after. */
  @Test
  void theEventOfTheDeletionMayComeTwice() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    // Somebody else, whose last email is still to be written.
    database.update(
        "INSERT INTO identity.farewells (user_id, email, created_at) VALUES (?, ?, now())", addAccount(RAHUL), RAHUL);
    assertThat(delete(browser, PASSWORD).status()).isEqualTo(204);
    awaitEveryListener();
    assertThat(INBOX).hasSize(1);

    var transaction = new TransactionTemplate(transactions);
    for (int again = 0; again < 2; again++) {
      transaction.executeWithoutResult(
          status -> events.publishEvent(new AccountDeleted(new UserId(priya), CLOCK.instant())));
      awaitEveryListener();
    }

    assertThat(INBOX).as("one email").hasSize(1);
    assertThat(eventsOf(priya))
        .containsOnly(
            Map.entry("cart.delete_of_account", "COMPLETED"),
            Map.entry("app.reviews_of_deleted_account", "COMPLETED"),
            Map.entry("identity.account_deleted_email", "COMPLETED"));
    deletion.delete(new UserId(priya));
    assertThat(requestsOf(priya)).as("a second deletion changes nothing").containsExactly("DELETE DONE");
    assertThat(farewells()).as("only their own address is forgotten").containsExactly(RAHUL);
  }

  /** D9: the last email cannot be written now. The rest goes on, the address waits, and the shop tries again. */
  @Test
  void aStepThatFailsIsTriedAgainAndStopsNoOther() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    addCart(priya);
    // The post office stays closed for longer than the shop waits for it.
    POST_OFFICE.lock();
    try {
      assertThat(delete(browser, PASSWORD).status()).isEqualTo(204);
      await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(eventsOf(priya))
          .contains(
              Map.entry("cart.delete_of_account", "COMPLETED"),
              Map.entry("identity.account_deleted_email", "FAILED")));
    } finally {
      POST_OFFICE.unlock();
    }
    assertThat(cartsOf(priya)).isZero();
    assertThat(INBOX).isEmpty();
    assertThat(farewells()).containsExactly(PRIYA);
    assertThat(isSignedIn(browser)).isFalse();

    CLOCK.advance(Duration.ofMinutes(2));
    job("event_retry").run();
    awaitListeners();

    assertThat(INBOX).extracting(Sent::key).containsExactly("identity.account_deleted/" + priya);
    assertThat(farewells()).isEmpty();
  }

  /** D10: an address where nothing arrives gets no email, and is forgotten there too. */
  @Test
  void anAddressOnTheListOfStoppedOnesIsForgottenThereToo() {
    addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    database.update(
        "INSERT INTO notification.email_suppressions (email, reason, created_at) VALUES (?, 'BOUNCE', now())", PRIYA);
    database.update(
        "INSERT INTO notification.email_suppressions (email, reason, created_at) VALUES (?, 'BOUNCE', now())", RAHUL);

    assertThat(delete(browser, PASSWORD).status()).isEqualTo(204);
    awaitListeners();

    assertThat(INBOX).isEmpty();
    assertThat(farewells()).isEmpty();
    assertThat(database.queryForList("SELECT email::text FROM notification.email_suppressions", String.class))
        .containsExactly(RAHUL);
  }

  /** D11: an address that nobody could write to is kept a week for a person to look, and no longer. */
  @Test
  void anAddressForTheLastEmailIsKeptAWeekAtMost() {
    UUID priya = addAccount(PRIYA);
    UUID rahul = addAccount(RAHUL);
    var now = CLOCK.instant();
    String farewell = "INSERT INTO identity.farewells (user_id, email, created_at) VALUES (?, ?, ?)";
    database.update(farewell, priya, PRIYA, Timestamp.from(now.minus(Duration.ofDays(7))));
    database.update(farewell, rahul, RAHUL, Timestamp.from(now.minus(Duration.ofDays(7)).plusSeconds(1)));

    job("link_cleanup").run();

    assertThat(farewells()).containsExactly(RAHUL);
  }

  /**
   * D12: a page saves an address while the account is being deleted in another window. The deletion is not finished
   * yet, so the page is still signed in; it waits, and is then refused, and no address stays behind.
   */
  @Test
  void aRequestThatBeganBeforeTheDeletionWritesNothingAfterIt() throws Exception {
    UUID priya = addAccount(PRIYA);
    Browser saving = signedIn(PRIYA);
    Browser naming = signedIn(PRIYA);
    try (var threads = Executors.newFixedThreadPool(2)) {
      var waiting = new ArrayList<Future<Answer>>();
      new TransactionTemplate(transactions)
          .executeWithoutResult(
              status -> {
                users.holdForDeletion(new UserId(priya)).orElseThrow();
                users.delete(new UserId(priya), Instant.now());
                waiting.add(threads.submit(() -> saving.post("/api/v1/me/addresses", home())));
                waiting.add(threads.submit(() -> naming.put("/api/v1/me/name", Map.of("name", NAME))));
                await().until(() -> waitingForALock() == 2);
              });

      for (Future<Answer> request : waiting) {
        Answer answer = request.get(20, TimeUnit.SECONDS);
        assertThat(answer.status()).as(answer.body()).isEqualTo(401);
        assertThat(answer.code()).isIn("unauthenticated", "account_deleted");
      }
    }
    assertThat(rowsThatName(priya)).isEmpty();
    assertThat(database.queryForObject("SELECT name FROM identity.users WHERE id = ?", String.class, priya)).isNull();
  }

  /** D13: the other way round: an address that was being saved first is seen by the deletion, and goes too. */
  @Test
  void anAddressThatWasBeingSavedFirstIsDeletedToo() throws Exception {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    try (var threads = Executors.newSingleThreadExecutor()) {
      var waiting = new ArrayList<Future<Answer>>();
      new TransactionTemplate(transactions)
          .executeWithoutResult(
              status -> {
                database.update(
                    """
                    INSERT INTO identity.addresses (user_id, name, phone, line1, city, state, pincode, created_at)
                    VALUES (?, ?, ?, ?, 'Lucknow', 'UTTAR_PRADESH', '226010', now())
                    """,
                    priya,
                    NAME,
                    PHONE,
                    HOME);
                waiting.add(threads.submit(() -> delete(browser, PASSWORD)));
                await().until(() -> waitingForALock() == 1);
              });

      assertThat(waiting.getFirst().get(20, TimeUnit.SECONDS).status()).isEqualTo(204);
    }
    // The address for the last email stands there until the email is written.
    awaitListeners();
    assertThat(rowsThatName(priya)).containsOnlyKeys("identity.data_requests");
  }

  // The rules of the database

  /** D14: every table that names an account, found in the database itself, so that a new one cannot be forgotten. */
  @Test
  void noTableTakesARowForADeletedAccount() {
    UUID priya = addAccount(PRIYA);
    deletion.delete(new UserId(priya));

    List<String> tables =
        database.queryForList(
            """
            SELECT conrelid::regclass::text FROM pg_constraint
             WHERE contype = 'f' AND confrelid = 'identity.users'::regclass ORDER BY 1
            """,
            String.class);
    List<String> guarded =
        database.queryForList(
            "SELECT tgrelid::regclass::text FROM pg_trigger WHERE tgname = 'nothing_for_a_deleted_account' ORDER BY 1",
            String.class);

    assertThat(tables).contains("identity.addresses", "identity.user_sessions");
    // The farewell is written in the deletion itself, just before the account is gone.
    assertThat(guarded)
        .as("a new table with something of a shopper needs the trigger nothing_for_a_deleted_account, and either"
            + " identity.users_take_along deletes its rows, or the design says why they stay")
        .containsExactlyElementsOf(tables.stream().filter(table -> !table.equals("identity.farewells")).toList());
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO identity.consents (user_id, purpose, policy_version, granted_at)"
                        + " VALUES (?, 'MARKETING_EMAILS', 'draft', now())",
                    priya))
        .hasMessageContaining("users_deleted_is_final");
  }

  /** D15: a deleted account holds nothing and never comes back, whoever writes to the table. */
  @Test
  void theTableItselfKeepsADeletedAccountEmptyAndDeleted() {
    UUID priya = addAccount(PRIYA);
    UUID rahul = addAccount(RAHUL);
    for (String keeps :
        List.of(
            "email = NULL, password_hash = NULL, name = 'Priya'",
            "email = NULL, name = NULL",
            "password_hash = NULL",
            "email = NULL, password_hash = NULL, google_subject = '167'",
            "email = NULL, password_hash = NULL, role = 'ADMIN'",
            "email = NULL, password_hash = NULL, deleted_at = NULL")) {
      String when = keeps.contains("deleted_at") ? "" : ", deleted_at = now()";
      assertThatThrownBy(
              () ->
                  database.update(
                      "UPDATE identity.users SET status = 'DELETED', " + keeps + when + " WHERE id = ?", rahul))
          .as(keeps)
          .hasMessageContaining("users_deleted_keep_nothing");
    }
    assertThatThrownBy(() -> database.update("UPDATE identity.users SET email = NULL WHERE id = ?", rahul))
        .as("an account that is open has an address")
        .hasMessageContaining("users_deleted_keep_nothing");
    assertThatThrownBy(() -> database.update("UPDATE identity.users SET deleted_at = now() WHERE id = ?", rahul))
        .hasMessageContaining("users_deleted_keep_nothing");

    deletion.delete(new UserId(priya));
    for (String change :
        List.of("status = 'ACTIVE', email = 'x@example.com', deleted_at = NULL", "deleted_at = now()", "role = role")) {
      assertThatThrownBy(() -> database.update("UPDATE identity.users SET " + change + " WHERE id = ?", priya))
          .as(change)
          .hasMessageContaining("users_deleted_is_final");
    }
    assertThatThrownBy(() -> database.update("DELETE FROM identity.consents WHERE user_id = ?", rahul))
        .as("the shop itself still may not delete a record of consent")
        .hasMessageContaining("permission denied");
  }

  // What others see of it

  /** D16: for admins it is as if the account had never been, on every page of accounts. */
  @Test
  void adminsDoNotSeeADeletedAccount() {
    Browser admin = people.admin(port).browser();
    UUID priya = addAccount(PRIYA);
    UUID rahul = addAccount(RAHUL);
    assertThat(admin.get("/api/v1/admin/users/" + priya).status()).isEqualTo(200);
    String listBefore = admin.get("/api/v1/admin/users").body();
    assertThat(listBefore).contains(priya.toString(), rahul.toString());
    int before = JSON(admin.get("/api/v1/admin/users")).required("totalItems").asInt();

    deletion.delete(new UserId(priya));

    assertThat(admin.get("/api/v1/admin/users").body()).doesNotContain(priya.toString()).contains(rahul.toString());
    assertThat(JSON(admin.get("/api/v1/admin/users")).required("totalItems").asInt()).isEqualTo(before - 1);
    assertRefused(admin.get("/api/v1/admin/users/" + priya), 404, "account_not_found");
    for (String status : List.of("ACTIVE", "DISABLED")) {
      assertRefused(
          admin.put("/api/v1/admin/users/" + priya + "/status", Map.of("status", status)), 404, "account_not_found");
    }
    assertThat(statusOf(priya)).isEqualTo("DELETED");
  }

  /** D17: an email about the account that was on its way is not written any more, and nothing fails over it. */
  @Test
  void anEmailThatWasStillToBeWrittenIsNot(CapturedOutput output) {
    UUID priya = addAccount(PRIYA);
    var user = new UserId(priya);
    deletion.delete(user);
    awaitListeners();
    INBOX.clear();

    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              events.publishEvent(new PasswordChanged(user, CLOCK.instant()));
              events.publishEvent(new AuthenticatorSetUp(user, CLOCK.instant()));
              events.publishEvent(new DataExported(user, UUID.randomUUID(), CLOCK.instant()));
            });
    awaitListeners();

    assertThat(INBOX).isEmpty();
    assertThat(eventsOf(priya).values()).containsOnly("COMPLETED");
    assertThat(shoppers.contactOf(user)).isNull();
    assertThat(Logs.withEvent(output, "shopper_is_gone")).hasSize(1);
  }

  /** D18: a registration of the same address still waits for its link. It would hold the address for a day more. */
  @Test
  void aRegistrationOfTheAddressThatWaitsGoesToo() {
    addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    for (String email : List.of(PRIYA, RAHUL)) {
      database.update(
          """
          INSERT INTO identity.registrations
              (email, password_hash, token_hash, expires_at, asked_at, policy_version, marketing_emails)
          VALUES (?, 'x', sha256(?::bytea), now() + interval '1 day', now(), 'draft', false)
          """,
          email,
          email);
    }

    assertThat(delete(browser, PASSWORD).status()).isEqualTo(204);

    assertThat(tablesWith(PRIYA)).doesNotContain("identity.registrations");
    assertThat(tablesWith(RAHUL)).as("somebody else's waits on").contains("identity.registrations");
  }

  // Helpers.

  private static Answer delete(Browser browser, String password) {
    var form = new HashMap<String, Object>();
    form.put("currentPassword", password);
    return browser.post(DELETION, form);
  }

  private static void assertRefused(Answer answer, int status, String code) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    assertThat(answer.code()).isEqualTo(code);
  }

  /** Nothing of a deletion happened, and the browser is still signed in. */
  private void assertUntouched(UUID account, Browser browser) {
    assertThat(statusOf(account)).isEqualTo("ACTIVE");
    assertThat(isSignedIn(browser)).isTrue();
    assertThat(requestsOf(account)).isEmpty();
    assertThat(farewells()).isEmpty();
    assertThat(eventsOf(account)).isEmpty();
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM orders.leaving_shoppers WHERE user_id = ? AND closed_until > now()",
                Integer.class,
                account))
        .as("a promise that keeps them from ordering")
        .isZero();
  }

  private static JsonNode JSON(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return Checkout.JSON.readTree(answer.body());
  }

  private static Map<String, Object> home() {
    var form = new HashMap<>(Checkout.addressForm("UTTAR_PRADESH", PINCODE, HOME));
    form.put("name", NAME);
    form.put("phone", PHONE);
    return form;
  }

  /** Saves the address, and returns its id. */
  private static String homeOf(Browser browser) {
    Answer answer = browser.post("/api/v1/me/addresses", home());
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return Checkout.JSON.readTree(answer.body()).required("id").asString();
  }

  private static void order(Browser browser, String sku, String home) {
    Checkout.add(browser, sku, 1);
    placed(
        place(
            browser,
            UUID.randomUUID().toString(),
            home,
            "CASH_ON_DELIVERY",
            totalOf(browser, home, "CASH_ON_DELIVERY")));
  }

  private UUID theOrderOf(UUID shopper) {
    return database.queryForObject("SELECT id FROM orders.orders WHERE user_id = ?", UUID.class, shopper);
  }

  /** The key of an app for codes, from a time as an admin. */
  private void addKeyForCodes(UUID account) {
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, created_at) VALUES (?, ?, now())",
        account,
        "made up".getBytes());
  }

  private void addCart(UUID account) {
    database.update("INSERT INTO cart.carts (user_id, created_at, changed_at) VALUES (?, now(), now())", account);
    database.update("INSERT INTO cart.wishlists (user_id, created_at) VALUES (?, now())", account);
  }

  private int cartsOf(UUID account) {
    return database.queryForObject("SELECT count(*) FROM cart.carts WHERE user_id = ?", Integer.class, account);
  }

  private int wishlistsOf(UUID account) {
    return database.queryForObject("SELECT count(*) FROM cart.wishlists WHERE user_id = ?", Integer.class, account);
  }

  private String statusOf(UUID account) {
    return database.queryForObject("SELECT status FROM identity.users WHERE id = ?", String.class, account);
  }

  private UUID idOfAccount(String email) {
    return database.queryForObject("SELECT id FROM identity.users WHERE email = ?::citext", UUID.class, email);
  }

  private List<String> requestsOf(UUID account) {
    return database.queryForList(
        "SELECT kind || ' ' || status FROM identity.data_requests WHERE user_id = ? ORDER BY asked_at",
        String.class,
        account);
  }

  private List<String> auditOf(UUID account) {
    return database.queryForList(
        "SELECT actor || ' ' || actor_id || ' ' || action FROM audit.audit_log WHERE subject LIKE ? AND action ="
            + " 'USER_DELETED'",
        String.class,
        "%" + account);
  }

  private List<String> farewells() {
    return database.queryForList("SELECT email::text FROM identity.farewells ORDER BY created_at", String.class);
  }

  /** Where each listener of the shop stands with the events of the account's deletion and what comes after it. */
  private Map<String, String> eventsOf(UUID account) {
    var found = new HashMap<String, String>();
    database.query(
        """
        SELECT listener_id, max(status) AS status FROM platform.event_publication
         WHERE serialized_event LIKE ?
           AND listener_id IN ('cart.delete_of_account', 'identity.account_deleted_email', 'app.reviews_of_deleted_account',
                               'identity.password_changed_email', 'identity.authenticator_set_up_email',
                               'identity.data_exported_email')
         GROUP BY listener_id
        """,
        row -> {
          found.put(row.getString("listener_id"), row.getString("status"));
        },
        "%" + account + "%");
    return found;
  }

  /** A published review, pointing at a delivery of the product to the account (#160), published by an admin (#161). */
  private void reviewed(UUID account, UUID order, String sku, String product, String shownAs) {
    database.update(
        """
        INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
        VALUES (?, ?::uuid, ?, ?::uuid, 'Black', now())
        """,
        order,
        sku,
        account,
        product);
    database.update(
        """
        INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                    written_at, changed_at, published_at, decided_at, decided_by)
        VALUES (?, ?::uuid, ?, ?::uuid, 5, 'Good', 'It works.', ?, 'PUBLISHED', now(), now(), now(), now(), uuidv7())
        """,
        account,
        product,
        order,
        sku,
        shownAs);
  }

  private int reviewRowsOf(UUID account) {
    return database.queryForObject(
        """
        SELECT (SELECT count(*) FROM review.reviews WHERE user_id = ?)
             + (SELECT count(*) FROM review.purchases WHERE user_id = ?)
        """,
        Integer.class,
        account,
        account);
  }

  /** The news for the website that a product's page shows something else now. */
  private int pageNewsOf(String product) {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'catalog.product_page_outdated' AND serialized_event LIKE ?
        """,
        Integer.class,
        "%" + product + "%");
  }

  private void awaitEveryListener() {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE status NOT IN ('COMPLETED', 'FAILED', 'ABANDONED')
                    """,
                    Boolean.class));
  }

  private int waitingForALock() {
    return database.queryForObject(
        "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'",
        Integer.class);
  }

  private Job job(String name) {
    return jobs.stream().filter(job -> job.name().equals(name)).findFirst().orElseThrow();
  }

  /** Every table of the shop whose rows hold these words anywhere, in capitals or not. */
  private List<String> tablesWith(String words) {
    List<String> tables =
        database.queryForList(
            """
            SELECT quote_ident(schemaname) || '.' || quote_ident(tablename) FROM pg_tables
             WHERE schemaname NOT IN ('pg_catalog', 'information_schema', 'public')
               AND has_schema_privilege(schemaname, 'USAGE')
               AND has_table_privilege(quote_ident(schemaname) || '.' || quote_ident(tablename), 'SELECT')
             ORDER BY 1
            """,
            String.class);
    assertThat(tables).as("the search looks everywhere").hasSizeGreaterThan(40);
    return tables.stream()
        .filter(
            table ->
                database.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM " + table + " held WHERE strpos(lower(held::text), lower(?)) > 0)",
                    Boolean.class,
                    words))
        .toList();
  }

  /** Every table with rows that belong to an account, as the database itself knows them. */
  private List<String> tablesOfAccounts() {
    return database.queryForList(
        """
        SELECT conrelid::regclass::text FROM pg_constraint
         WHERE contype = 'f' AND confrelid = 'identity.users'::regclass
         ORDER BY 1
        """,
        String.class);
  }

  /** The account's row and every row of identity that belongs to it, as text. */
  private List<String> everythingOf(UUID account) {
    var rows = new ArrayList<>(
        database.queryForList("SELECT u::text FROM identity.users u WHERE id = ?", String.class, account));
    for (String table : tablesOfAccounts()) {
      rows.addAll(
          database.queryForList(
              "SELECT held::text FROM " + table + " held WHERE user_id = ? ORDER BY 1", String.class, account));
    }
    return rows;
  }

  /** How many rows of each table of identity name the account, without those that have none. */
  private Map<String, Integer> rowsThatName(UUID account) {
    var found = new HashMap<String, Integer>();
    for (String table : tablesOfAccounts()) {
      int rows =
          database.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, account);
      if (rows > 0) {
        found.put(table, rows);
      }
    }
    return found;
  }

  private String everythingOfTheOrder(OrderId order) {
    return rows("SELECT o::text FROM orders.orders o WHERE id = ?", order)
        + rows("SELECT i::text FROM orders.order_items i WHERE order_id = ? ORDER BY position", order)
        + rows("SELECT h::text FROM orders.order_status_history h WHERE order_id = ? ORDER BY at, id", order)
        + rows("SELECT a::text FROM orders.attempts a WHERE order_id = ?", order);
  }

  private String everythingOfTheInvoice(OrderId order) {
    String invoice = "(SELECT id FROM invoice.invoices WHERE order_id = ?)";
    String note = "(SELECT id FROM invoice.credit_notes WHERE invoice_id = " + invoice + ")";
    return rows("SELECT i::text FROM invoice.invoices i WHERE order_id = ?", order)
        + rows("SELECT l::text FROM invoice.invoice_lines l WHERE invoice_id = " + invoice + " ORDER BY 1", order)
        + rows("SELECT p::text FROM invoice.invoice_pdfs p WHERE invoice_id = " + invoice, order)
        + rows("SELECT n::text FROM invoice.credit_notes n WHERE id = " + note, order)
        + rows("SELECT l::text FROM invoice.credit_note_lines l WHERE credit_note_id = " + note + " ORDER BY 1", order)
        + rows("SELECT p::text FROM invoice.credit_note_pdfs p WHERE credit_note_id = " + note, order);
  }

  private String rows(String sql, OrderId order) {
    List<String> rows = database.queryForList(sql, String.class, order.value());
    assertThat(rows).as(sql).isNotEmpty();
    return String.join("\n", rows) + "\n";
  }

  private byte[] pdfOf(OrderId order) {
    return Base64.getDecoder().decode(invoices.pdfOf(order).base64());
  }

  private static List<Answer> atOnce(List<Supplier<Answer>> requests) throws Exception {
    var gate = new CyclicBarrier(requests.size());
    try (var threads = Executors.newFixedThreadPool(requests.size())) {
      List<Future<Answer>> running =
          requests.stream()
              .map(
                  request ->
                      threads.submit(
                          () -> {
                            gate.await();
                            return request.get();
                          }))
              .toList();
      var answers = new ArrayList<Answer>();
      for (Future<Answer> answer : running) {
        answers.add(answer.get(60, TimeUnit.SECONDS));
      }
      return answers;
    }
  }
}
