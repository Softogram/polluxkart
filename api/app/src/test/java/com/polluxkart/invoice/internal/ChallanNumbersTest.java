package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.atOnce;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.numbers;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfBoth;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfChallans;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.Invoicing.twoYearsOfChallans;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssuedChallan;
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
 * The numbers of the delivery challans: a series of their own for each financial year, with no gap, even when many come
 * at once or one is tried again (#434). The ids are those of the test plan, docs/design/test/issue-434-delivery-challan.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
class ChallanNumbersTest {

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

  /** N1: invoices, credit notes and challans of one year are three series, each from 1. */
  @Test
  void theChallansOfAYearAreCountedApart() {
    FinancialYear year = ownYearOfBoth();
    Instant day = dayOf(year, 0);
    List<OrderId> orders = IntStream.range(0, 3).mapToObj(i -> invoicing.at(day).issue(phone()).order()).toList();

    assertThat(sentAgain(day, orders.get(2)).number()).isEqualTo("DC/" + year.inShort() + "/000001");
    assertThat(invoicing.creditNotesAt(day).issue(orders.get(1), CreditNoteReason.SENT_BACK).number())
        .isEqualTo("CN/" + year.inShort() + "/000001");
    assertThat(invoicing.at(day).issue(phone()).number()).isEqualTo("PK/" + year.inShort() + "/000004");
    assertThat(sentAgain(day, orders.get(0)).number()).isEqualTo("DC/" + year.inShort() + "/000002");

    assertThat(invoicing.lastChallanCounted(year)).isEqualTo(2);
    assertThat(invoicing.lastCreditNoteCounted(year)).isEqualTo(1);
    assertThat(invoicing.lastCounted(year)).isEqualTo(4);
  }

  /** N2: twelve replacements leave at once in a year without a challan, and one of them fails in its last step. */
  @Test
  void manyAtOnceLeaveNoGapAlsoWhenOneFails() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      FinancialYear year = ownYearOfChallans();
      Challans challans = invoicing.challansAt(dayOf(year, 100));
      List<OrderId> orders = IntStream.range(0, 12).mapToObj(i -> invoicing.invoiced()).toList();
      OrderId failing = orders.get(round * 2);
      FAILING.add(failing);

      List<Object> answers =
          atOnce(orders.stream().map(order -> (Callable<IssuedChallan>) () -> challans.issue(order)).toList());

      assertThat(answers.get(round * 2)).as("round %d", round).isInstanceOf(IllegalStateException.class);
      assertThat(answers.stream().filter(IssuedChallan.class::isInstance).map(IssuedChallan.class::cast))
          .as("round %d: what each was told", round)
          .extracting(IssuedChallan::number)
          .containsExactlyInAnyOrderElementsOf(numbers("DC", year, 11));
      assertThat(invoicing.challansOf(year)).as("round %d", round).isEqualTo(numbers("DC", year, 11));
      assertThat(invoicing.lastChallanCounted(year)).isEqualTo(11);
      assertThat(challans.of(List.of(failing))).as("nothing of the failed one stays").isEmpty();

      FAILING.clear();
      assertThat(challans.issue(failing).number()).as("the repeat").isEqualTo(numbers("DC", year, 12).getLast());
    }
  }

  /** N3: a lost answer is asked again, while the first ask still runs. */
  @Test
  void oneOrderAskedManyTimesAtOnceHasOneChallan() throws Exception {
    FinancialYear year = ownYearOfChallans();
    Challans challans = invoicing.challansAt(dayOf(year, 100));
    for (int round = 1; round <= ROUNDS; round++) {
      OrderId order = invoicing.invoiced();

      List<Object> answers =
          atOnce(IntStream.range(0, 8).mapToObj(i -> (Callable<IssuedChallan>) () -> challans.issue(order)).toList());

      assertThat(answers).as("round %d", round).hasSize(8).containsOnly(challans.issue(order));
      assertThat(invoicing.challansOf(year)).isEqualTo(numbers("DC", year, round));
    }
  }

  /** N4: the last moment of 31 March and the first of 1 April, by the clocks in India. */
  @Test
  void aNewFinancialYearBeginsAtOneAgain() {
    FinancialYear[] years = twoYearsOfChallans();
    FinancialYear ending = years[0];
    FinancialYear beginning = years[1];
    Instant midnight = LocalDate.of(beginning.begins(), 4, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
    sentAgain(dayOf(ending, 0), invoicing.invoiced());

    // The database keeps microseconds, so the last nanosecond must not be rounded into the new year.
    IssuedChallan last = sentAgain(midnight.minusNanos(1), invoicing.invoiced());
    IssuedChallan first = sentAgain(midnight, invoicing.invoiced());

    assertThat(last.number()).isEqualTo("DC/" + ending.inShort() + "/000002");
    assertThat(last.issuedAt()).isEqualTo(midnight.minusNanos(1_000));
    assertThat(first.number()).isEqualTo("DC/" + beginning.inShort() + "/000001");
    assertThat(first.issuedAt()).isEqualTo(midnight);
    assertThat(invoicing.challansAt(midnight).of(List.of(first.order(), last.order())))
        .as("read back, the oldest first")
        .containsExactly(last, first);
  }

  /** N5: parcels leave, come back and leave again at the same time, and no series loses a number to another. */
  @Test
  void allThreeSeriesAtOnceStayWhole() throws Exception {
    FinancialYear ofInvoices = ownYear();
    FinancialYear ofCreditNotes = ownYearOfCreditNotes();
    FinancialYear ofChallans = ownYearOfChallans();
    for (int round = 1; round <= ROUNDS; round++) {
      List<OrderId> back = IntStream.range(0, 4).mapToObj(i -> invoicing.invoiced()).toList();
      List<OrderId> again = IntStream.range(0, 4).mapToObj(i -> invoicing.invoiced()).toList();

      List<Object> answers =
          atOnce(
              IntStream.range(0, 4)
                  .boxed()
                  .flatMap(
                      i ->
                          Stream.<Callable<Object>>of(
                              () ->
                                  invoicing
                                      .creditNotesAt(dayOf(ofCreditNotes, 100))
                                      .issue(back.get(i), CreditNoteReason.SENT_BACK),
                              () -> sentAgain(dayOf(ofChallans, 100), again.get(i)),
                              () -> invoicing.at(dayOf(ofInvoices, 100)).issue(phone())))
                  .toList());

      assertThat(answers.stream().filter(IssuedCreditNote.class::isInstance)).as("round %d", round).hasSize(4);
      assertThat(answers.stream().filter(IssuedChallan.class::isInstance)).as("round %d", round).hasSize(4);
      assertThat(answers.stream().filter(IssuedInvoice.class::isInstance)).as("round %d", round).hasSize(4);
      assertThat(invoicing.challansOf(ofChallans)).isEqualTo(numbers("DC", ofChallans, 4 * round));
      assertThat(invoicing.creditNotesOf(ofCreditNotes)).isEqualTo(numbers("CN", ofCreditNotes, 4 * round));
      assertThat(invoicing.numbersOf(ofInvoices)).isEqualTo(numbers("PK", ofInvoices, 4 * round));
    }
  }

  /** N6: a number of 17 signs is refused, and nothing is counted for it. */
  @Test
  void theLastNumberOfAYearHasSixteenSigns() {
    FinancialYear year = ownYearOfChallans();
    // As if the year had so many already. Only the owner of the tables can write there.
    TableOwner.does("INSERT INTO invoice.challan_sequences VALUES (%d, 9999998)".formatted(year.begins()));
    Instant day = dayOf(year, 300);

    assertThat(sentAgain(day, invoicing.invoiced()).number())
        .isEqualTo("DC/" + year.inShort() + "/9999999")
        .hasSize(16);
    OrderId next = invoicing.invoiced();
    assertThatThrownBy(() -> sentAgain(day, next))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_NUMBERS_USED_UP));
    assertThat(invoicing.lastChallanCounted(year)).isEqualTo(9_999_999);
  }

  /** N7: an order without an invoice is refused between two others, and takes no number. */
  @Test
  void aRefusalLosesNoNumber() {
    FinancialYear year = ownYearOfChallans();
    Instant day = dayOf(year, 10);
    var numbers = new ArrayList<String>();

    numbers.add(sentAgain(day, invoicing.invoiced()).number());
    assertThatThrownBy(() -> sentAgain(day, phone().order())).isInstanceOf(ServiceException.class);
    numbers.add(sentAgain(day, invoicing.invoiced()).number());

    assertThat(numbers).isEqualTo(numbers("DC", year, 2));
    assertThat(LONG_AGO).as("the year of the invoices is another one").isNotEqualTo(year);
  }

  private IssuedChallan sentAgain(Instant moment, OrderId order) {
    return invoicing.challansAt(moment).issue(order);
  }
}
