package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.atOnce;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.numbers;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfBoth;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The credit notes of a financial year have numbers of their own without a gap, whoever asks at once and whatever fails
 * (#157). The ids are those of the test plan, docs/design/test/issue-157-credit-notes.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
class CreditNoteNumbersTest {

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

  /** N1: in a year of which the database knows nothing, and beside the invoices of the same year. */
  @Test
  void theCreditNotesOfAYearAreCountedApartFromItsInvoices() {
    var year = ownYearOfBoth();
    Instant day = dayOf(year, 0);
    List<OrderId> orders = IntStream.range(0, 3).mapToObj(i -> invoicing.at(day).issue(phone()).order()).toList();
    assertThat(invoicing.lastCreditNoteCounted(year)).isNull();

    assertThat(sentBack(day, orders.get(2)).number()).isEqualTo("CN/" + year.inShort() + "/000001");
    assertThat(invoicing.at(day).issue(phone()).number()).isEqualTo("PK/" + year.inShort() + "/000004");
    assertThat(sentBack(day, orders.get(0)).number()).isEqualTo("CN/" + year.inShort() + "/000002");

    assertThat(invoicing.lastCreditNoteCounted(year)).isEqualTo(2);
    assertThat(invoicing.lastCounted(year)).isEqualTo(4);
  }

  /** N2: twelve parcels come back at once in a year without a credit note, and one of them fails in its last step. */
  @Test
  void manyAtOnceLeaveNoGapAlsoWhenOneFails() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      FinancialYear year = ownYearOfCreditNotes();
      CreditNotes notes = invoicing.creditNotesAt(dayOf(year, 100));
      List<OrderId> orders = IntStream.range(0, 12).mapToObj(i -> invoicing.invoiced()).toList();
      OrderId failing = orders.get(round * 2);
      FAILING.add(failing);

      List<Object> answers =
          atOnce(
              orders.stream()
                  .map(order -> (Callable<IssuedCreditNote>) () -> notes.issue(order, CreditNoteReason.SENT_BACK))
                  .toList());

      assertThat(answers.get(round * 2)).as("round %d", round).isInstanceOf(IllegalStateException.class);
      assertThat(answers.stream().filter(IssuedCreditNote.class::isInstance).map(IssuedCreditNote.class::cast))
          .as("round %d: what each was told", round)
          .extracting(IssuedCreditNote::number)
          .containsExactlyInAnyOrderElementsOf(numbers("CN", year, 11));
      assertThat(invoicing.creditNotesOf(year)).as("round %d", round).isEqualTo(numbers("CN", year, 11));
      assertThat(invoicing.lastCreditNoteCounted(year)).isEqualTo(11);
      assertThat(notes.of(List.of(failing))).as("nothing of the failed one stays").isEmpty();

      FAILING.clear();
      assertThat(notes.issue(failing, CreditNoteReason.SENT_BACK).number())
          .as("the repeat")
          .isEqualTo(numbers("CN", year, 12).getLast());
    }
  }

  /** N3: a lost answer is asked again, and two admins may take one order back at once, each for a reason. */
  @Test
  void oneOrderAskedManyTimesAtOnceHasOneCreditNote() throws Exception {
    FinancialYear year = ownYearOfCreditNotes();
    CreditNotes notes = invoicing.creditNotesAt(dayOf(year, 100));
    for (int round = 1; round <= ROUNDS; round++) {
      OrderId order = invoicing.invoiced();

      List<Object> answers =
          atOnce(
              IntStream.range(0, 8)
                  .mapToObj(
                      i ->
                          (Callable<IssuedCreditNote>)
                              () -> notes.issue(order, CreditNoteReason.values()[i % 2]))
                  .toList());

      assertThat(answers)
          .as("round %d", round)
          .hasSize(8)
          .containsOnly(notes.issue(order, CreditNoteReason.SENT_BACK));
      assertThat(invoicing.creditNotesOf(year)).isEqualTo(numbers("CN", year, round));
    }
  }

  /** N4: the last moment of 31 March and the first of 1 April, by the clocks in India. */
  @Test
  void aNewFinancialYearBeginsAtOneAgain() {
    FinancialYear ending = ownYearOfCreditNotes();
    FinancialYear beginning = ownYearOfCreditNotes();
    assertThat(beginning.begins()).as("one after the other").isEqualTo(ending.begins() + 1);
    Instant midnight = LocalDate.of(beginning.begins(), 4, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
    sentBack(dayOf(ending, 0), invoicing.invoiced());

    // The database keeps microseconds, so the last nanosecond must not be rounded into the new year.
    IssuedCreditNote last = sentBack(midnight.minusNanos(1), invoicing.invoiced());
    IssuedCreditNote first = sentBack(midnight, invoicing.invoiced());

    assertThat(last.number()).isEqualTo("CN/" + ending.inShort() + "/000002");
    assertThat(last.issuedAt()).isEqualTo(midnight.minusNanos(1_000));
    assertThat(first.number()).isEqualTo("CN/" + beginning.inShort() + "/000001");
    assertThat(first.issuedAt()).isEqualTo(midnight);
    assertThat(invoicing.at(midnight).creditNotesOf(List.of(first.order(), last.order())))
        .as("read back, the oldest first")
        .containsExactly(last, first);
  }

  /** N5: parcels leave and come back at the same time, and neither series loses a number to the other. */
  @Test
  void invoicesAndCreditNotesAtOnceKeepBothSeriesWhole() throws Exception {
    var ofInvoices = ownYearOfBoth();
    FinancialYear year = ownYearOfCreditNotes();
    for (int round = 1; round <= ROUNDS; round++) {
      List<OrderId> back = IntStream.range(0, 6).mapToObj(i -> invoicing.invoiced()).toList();

      List<Object> answers =
          atOnce(
              back.stream()
                  .flatMap(
                      order ->
                          Stream.<Callable<Object>>of(
                              () -> sentBack(dayOf(year, 100), order),
                              () -> invoicing.at(dayOf(ofInvoices, 100)).issue(phone())))
                  .toList());

      assertThat(answers.stream().filter(IssuedCreditNote.class::isInstance)).as("round %d", round).hasSize(6);
      assertThat(answers.stream().filter(IssuedInvoice.class::isInstance)).as("round %d", round).hasSize(6);
      assertThat(invoicing.creditNotesOf(year)).isEqualTo(numbers("CN", year, 6 * round));
      assertThat(invoicing.numbersOf(ofInvoices)).isEqualTo(numbers("PK", ofInvoices, 6 * round));
    }
  }

  /** N6: a number of 17 signs is refused, and nothing is counted for it. */
  @Test
  void theLastNumberOfAYearHasSixteenSigns() {
    FinancialYear year = ownYearOfCreditNotes();
    // As if the year had so many already. Only the owner of the tables can write there.
    TableOwner.does("INSERT INTO invoice.credit_note_sequences VALUES (%d, 9999998)".formatted(year.begins()));
    Instant day = dayOf(year, 300);

    assertThat(sentBack(day, invoicing.invoiced()).number())
        .isEqualTo("CN/" + year.inShort() + "/9999999")
        .hasSize(16);
    OrderId next = invoicing.invoiced();
    assertThatThrownBy(() -> sentBack(day, next))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_NUMBERS_USED_UP));
    assertThat(invoicing.lastCreditNoteCounted(year)).isEqualTo(9_999_999);
  }

  /** N7: an order without an invoice is refused between two others, and takes no number. */
  @Test
  void aRefusalLosesNoNumber() {
    FinancialYear year = ownYearOfCreditNotes();
    Instant day = dayOf(year, 10);
    var numbers = new ArrayList<String>();

    numbers.add(sentBack(day, invoicing.invoiced()).number());
    assertThatThrownBy(() -> sentBack(day, phone().order())).isInstanceOf(ServiceException.class);
    numbers.add(sentBack(day, invoicing.invoiced()).number());

    assertThat(numbers).isEqualTo(numbers("CN", year, 2));
    assertThat(LONG_AGO).as("the year of the invoices is another one").isNotEqualTo(year);
  }

  private IssuedCreditNote sentBack(Instant moment, OrderId order) {
    return invoicing.creditNotesAt(moment).issue(order, CreditNoteReason.SENT_BACK);
  }
}
