package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.atOnce;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.numbers;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The numbers of a financial year have no gap and none comes twice, whoever asks at once and whatever fails. The ids are
 * those of the test plan, docs/design/test/issue-155-issue-invoices-gapless-numbering.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
class InvoiceNumbersTest {

  /** One burst is a coin toss. */
  private static final int ROUNDS = 5;

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Invoicing invoicing;

  @BeforeEach
  void aShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
  }

  @AfterEach
  void asANewShopHasThem() {
    FAILING.clear();
    invoicing.asANewShopHasThem();
  }

  /** N1: no row of the year's numbers exists before, and nobody made one for this test. */
  @Test
  void theFirstInvoiceOfAYearIsNumberOne() {
    FinancialYear year = ownYear();
    assertThat(invoicing.lastCounted(year)).isNull();

    IssuedInvoice first = invoicing.at(dayOf(year, 0)).issue(phone());

    assertThat(first.number()).isEqualTo("PK/" + year.inShort() + "/000001");
    assertThat(invoicing.lastCounted(year)).isEqualTo(1);
    assertThat(invoicing.at(dayOf(year, 1)).issue(phone()).number()).isEqualTo("PK/" + year.inShort() + "/000002");
  }

  /** N2: twelve orders ship at once in a year without an invoice, and one of them fails in its last step. */
  @Test
  void manyAtOnceLeaveNoGapAlsoWhenOneFails() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      FinancialYear year = ownYear();
      Invoices invoices = invoicing.at(dayOf(year, 100));
      List<IssueInvoice> orders = IntStream.range(0, 12).mapToObj(i -> phone()).toList();
      IssueInvoice failing = orders.get(round * 2);
      FAILING.add(failing.order());

      List<Object> answers =
          atOnce(orders.stream().map(order -> (Callable<IssuedInvoice>) () -> invoices.issue(order)).toList());

      assertThat(answers.get(round * 2)).as("round %d", round).isInstanceOf(IllegalStateException.class);
      assertThat(answers.stream().filter(IssuedInvoice.class::isInstance).map(IssuedInvoice.class::cast))
          .as("round %d: what each was told", round)
          .extracting(IssuedInvoice::number)
          .containsExactlyInAnyOrderElementsOf(numbers("PK", year, 11));
      assertThat(invoicing.numbersOf(year)).as("round %d", round).isEqualTo(numbers("PK", year, 11));
      assertThat(invoicing.lastCounted(year)).isEqualTo(11);

      FAILING.clear();
      assertThat(invoices.issue(failing).number()).as("the repeat").isEqualTo(numbers("PK", year, 12).getLast());
    }
  }

  /** N3: a lost answer is asked again, and two may ask for one order at once. */
  @Test
  void oneOrderAskedManyTimesAtOnceHasOneInvoice() throws Exception {
    FinancialYear year = ownYear();
    Invoices invoices = invoicing.at(dayOf(year, 100));
    for (int round = 1; round <= ROUNDS; round++) {
      IssueInvoice order = phone();

      List<Object> answers =
          atOnce(IntStream.range(0, 8).mapToObj(i -> (Callable<IssuedInvoice>) () -> invoices.issue(order)).toList());

      assertThat(answers).as("round %d", round).hasSize(8).containsOnly(invoices.issue(order));
      assertThat(invoicing.numbersOf(year)).isEqualTo(numbers("PK", year, round));
    }
  }

  /** N4: the last second of 31 March and the first of 1 April, by the clocks in India. */
  @Test
  void aNewFinancialYearBeginsAtOneAgain() {
    FinancialYear ending = ownYear();
    FinancialYear beginning = ownYear();
    assertThat(beginning.begins()).as("one after the other").isEqualTo(ending.begins() + 1);
    Instant midnight = LocalDate.of(beginning.begins(), 4, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
    invoicing.at(dayOf(ending, 0)).issue(phone());

    // The database keeps microseconds, so the last nanosecond must not be rounded into the new year.
    IssuedInvoice last = invoicing.at(midnight.minusNanos(1)).issue(phone());
    IssuedInvoice first = invoicing.at(midnight).issue(phone());

    assertThat(last.number()).isEqualTo("PK/" + ending.inShort() + "/000002");
    assertThat(last.issuedAt()).isEqualTo(midnight.minusNanos(1_000));
    assertThat(first.number()).isEqualTo("PK/" + beginning.inShort() + "/000001");
    assertThat(first.issuedAt()).isEqualTo(midnight);
    assertThat(invoicing.at(midnight).invoicesOf(List.of(first.order(), last.order())))
        .as("read back, the oldest first")
        .containsExactly(last, first);
  }

  /** N5: the place of a number whose answer is no: nothing is saved, and the next invoice takes it. */
  @Test
  void aRefusalLosesNoNumber() {
    FinancialYear year = ownYear();
    Invoices invoices = invoicing.at(dayOf(year, 10));
    invoices.issue(phone());

    var fromKarnataka = Invoicing.phoneLine(Invoicing.KARNATAKA, Invoicing.UP);
    assertThat(refusal(invoices, asked(Invoicing.KARNATAKA, Invoicing.UP, fromKarnataka)))
        .isEqualTo(InvoiceErrorCode.INVOICE_STATE_CHANGED);

    assertThat(invoices.issue(phone()).number()).isEqualTo("PK/" + year.inShort() + "/000002");
  }

  /** N6: a seventh digit fits beside a prefix of two signs, and not beside one of three. */
  @Test
  void theMillionthInvoiceHasSixteenSignsOrIsRefused() {
    FinancialYear withTwo = ownYear();
    counted(withTwo, "PK", 999_999);
    IssuedInvoice millionth = invoicing.at(dayOf(withTwo, 300)).issue(phone());
    assertThat(millionth.number()).isEqualTo("PK/" + withTwo.inShort() + "/1000000").hasSize(16);

    invoicing.complete(inLucknow("PKT"));
    FinancialYear withThree = ownYear();
    counted(withThree, "PKT", 999_998);
    Invoices invoices = invoicing.at(dayOf(withThree, 300));
    assertThat(invoices.issue(phone()).number()).isEqualTo("PKT/" + withThree.inShort() + "/999999").hasSize(16);
    assertThat(refusal(invoices, phone())).isEqualTo(InvoiceErrorCode.INVOICE_NUMBERS_USED_UP);
    assertThat(invoicing.lastCounted(withThree)).isEqualTo(999_999);
  }

  /** N7: the prefix of the year's first invoice is that of all of them, and a new year may have another. */
  @Test
  void thePrefixStaysOnceTheYearHasAnInvoice() {
    FinancialYear year = ownYear();
    FinancialYear next = ownYear();
    change(dayOf(year, 0), "AB");
    invoicing.at(dayOf(year, 1)).issue(phone());

    assertThatThrownBy(() -> change(dayOf(year, 2), "CD"))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_PREFIX_IN_USE));
    assertThat(prefix()).isEqualTo("AB");
    // Everything else may change.
    TaxSettingsAdmin settings = invoicing.settingsAt(dayOf(year, 3));
    settings.change(someone(), settings.read().typed().version(), renamed("AB"));
    assertThat(invoicing.at(dayOf(year, 4)).issue(phone()).number()).isEqualTo("AB/" + year.inShort() + "/000002");

    change(dayOf(next, 0), "CD");
    assertThat(invoicing.at(dayOf(next, 0)).issue(phone()).number()).isEqualTo("CD/" + next.inShort() + "/000001");
  }

  /** N8: an admin changes the prefix while the first invoice of the year is issued: one of the two is first. */
  @Test
  void thePrefixAndTheFirstInvoiceNeverPassEachOther() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      FinancialYear year = ownYear();
      String before = Objects.requireNonNull(prefix());
      String after = before.equals("PK") ? "AB" : "PK";
      TaxSettingsAdmin settings = invoicing.settingsAt(dayOf(year, 0));
      long version = settings.read().typed().version();

      List<Object> answers =
          atOnce(
              List.<Callable<Object>>of(
                  () -> invoicing.at(dayOf(year, 0)).issue(phone()),
                  () -> {
                    settings.change(someone(), version, inLucknow(after));
                    return "changed";
                  }));

      boolean changed = answers.get(1).equals("changed");
      assertThat(invoicing.numbersOf(year)).as("round %d", round).isEqualTo(numbers(changed ? after : before, year, 1));
      assertThat(prefix()).isEqualTo(changed ? after : before);
    }
  }

  private void change(Instant moment, String prefix) {
    TaxSettingsAdmin settings = invoicing.settingsAt(moment);
    settings.change(someone(), settings.read().typed().version(), inLucknow(prefix));
  }

  private static TaxSettings renamed(String prefix) {
    TaxSettings before = inLucknow(prefix);
    var details = Objects.requireNonNull(before.details());
    return TaxSettings.typed(
        before.state(),
        new TaxSettings.Details(
            "Example Traders and Sons",
            details.gstin(),
            details.addressLine1(),
            details.addressLine2(),
            details.city(),
            details.pincode(),
            prefix));
  }

  private String prefix() {
    return database.queryForObject("SELECT invoice_prefix FROM invoice.store_settings", String.class);
  }

  /** As if the year had so many invoices already. Only the owner of the tables can write there. */
  private static void counted(FinancialYear year, String prefix, long last) {
    TableOwner.does(
        "INSERT INTO invoice.invoice_sequences VALUES (%d, '%s', %d)".formatted(year.begins(), prefix, last));
  }

  private static ErrorCode refusal(Invoices invoices, IssueInvoice asked) {
    var refused = new ArrayList<ErrorCode>();
    assertThatThrownBy(() -> invoices.issue(asked))
        .isInstanceOfSatisfying(ServiceException.class, refusal -> refused.add(refusal.errorCode()));
    return refused.getFirst();
  }

  private static UserId someone() {
    return new UserId(UUID.randomUUID());
  }
}
