package com.polluxkart.invoice.internal.gstr1;

import static com.polluxkart.invoice.internal.gstr1.Sales.GSTIN;
import static com.polluxkart.invoice.internal.gstr1.Sales.GSTIN_OF_KARNATAKA;
import static com.polluxkart.invoice.internal.gstr1.Sales.KARNATAKA;
import static com.polluxkart.invoice.internal.gstr1.Sales.PHONES;
import static com.polluxkart.invoice.internal.gstr1.Sales.UP;
import static com.polluxkart.invoice.internal.gstr1.Sales.challan;
import static com.polluxkart.invoice.internal.gstr1.Sales.creditNote;
import static com.polluxkart.invoice.internal.gstr1.Sales.inTheState;
import static com.polluxkart.invoice.internal.gstr1.Sales.invoice;
import static com.polluxkart.invoice.internal.gstr1.Sales.largePhone;
import static com.polluxkart.invoice.internal.gstr1.Sales.noon;
import static com.polluxkart.invoice.internal.gstr1.Sales.smallPhone;
import static com.polluxkart.invoice.internal.gstr1.Sales.smallPhoneAtHome;
import static com.polluxkart.invoice.internal.gstr1.Sales.toAnotherState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.internal.gstr1.Gstr1.Counted;
import com.polluxkart.invoice.internal.gstr1.Gstr1.HsnAndRate;
import com.polluxkart.invoice.internal.gstr1.Gstr1.PlaceAndRate;
import com.polluxkart.invoice.internal.gstr1.Gstr1.Section;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Where each invoice and credit note counts, and that every table adds up (#158). The ids are those of the test plan. */
class Gstr1Test {

  private static final Money ONE_LAKH = new Money(1_00_000_00);
  private static final Instant DECEMBER = noon("2026-12-10");

  /** T1: Rule 59(4) says "more than one lakh rupees", GST included, and only between two states. */
  @ParameterizedTest
  @CsvSource({
    "10000001, KARNATAKA,     B2CL",
    "10000000, KARNATAKA,     B2CS",
    " 9999999, KARNATAKA,     B2CS",
    "10000001, UTTAR_PRADESH, B2CS",
    "99999999, UTTAR_PRADESH, B2CS",
  })
  void onlyALargeSaleToAnotherStateIsListedByItself(long value, IndianState place, Section section) {
    Document.Line line =
        place == UP ? inTheState(PHONES, 1800, 1, value, value) : toAnotherState(Kind.GOODS, PHONES, 1800, 1, value, value);

    Gstr1 gstr1 = Gstr1.of(List.of(invoice(1, DECEMBER, place, line)), List.of(), ONE_LAKH);

    assertThat(gstr1.parts()).extracting(Gstr1.Part::section).containsExactly(section);
    assertThat(gstr1.others()).hasSize(section == Section.B2CS ? 1 : 0);
  }

  /** T2: the limit is what the settings say, and it looks at the whole invoice and not at one rate of it. */
  @Test
  void theLimitLooksAtTheWholeInvoice() {
    Document twoRates =
        invoice(
            1,
            DECEMBER,
            KARNATAKA,
            toAnotherState(Kind.GOODS, PHONES, 1800, 1, 60_000_00, 50_847_46),
            toAnotherState(Kind.GOODS, "392690", 500, 1, 60_000_00, 57_142_86));

    assertThat(sectionsOf(ONE_LAKH, twoRates)).containsExactly(Section.B2CL, Section.B2CL);
    assertThat(sectionsOf(new Money(2_50_000_00), twoRates)).containsExactly(Section.B2CS, Section.B2CS);
  }

  /** T3: a credit note follows its invoice, whichever month that was. */
  @Test
  void aCreditNoteCountsWhereItsInvoiceDid() {
    Document large = invoice(1, noon("2026-10-05"), KARNATAKA, largePhone());
    Document small = invoice(2, noon("2026-10-05"), KARNATAKA, smallPhone());
    Document atHome = invoice(3, noon("2026-10-05"), UP, inTheState(PHONES, 1800, 1, 1_18_000_00, 1_00_000_00));

    Gstr1 gstr1 =
        Gstr1.of(
            List.of(creditNote(1, DECEMBER, large), creditNote(2, DECEMBER, small), creditNote(3, DECEMBER, atHome)),
            List.of(),
            ONE_LAKH);

    assertThat(gstr1.parts()).extracting(Gstr1.Part::section).containsExactly(Section.CDNUR, Section.B2CS, Section.B2CS);
    assertThat(gstr1.others())
        .containsOnly(
            entry(new PlaceAndRate(KARNATAKA, 1800), new Amounts(-999_00, -846_61, -152_39, 0, 0)),
            entry(
                new PlaceAndRate(UP, 1800), new Amounts(-1_18_000_00, -1_00_000_00, 0, -9_000_00, -9_000_00)));
    assertThat(gstr1.goods())
        .as("table 12 takes all three back")
        .containsOnly(
            entry(
                new HsnAndRate(Kind.GOODS, PHONES, 1800),
                new Counted(-3, new Amounts(-2_36_999_00, -2_00_846_61, -18_152_39, -9_000_00, -9_000_00))));
  }

  /** T4: until 30 November after the financial year of the invoice, in India. After it, a note stands in no table. */
  @ParameterizedTest
  @CsvSource({
    "2027-11-30T18:29:59.999Z, false", "2027-11-30T18:30:00Z, true",
  })
  void aLateCreditNoteStandsInNoTable(Instant issuedAt, boolean late) {
    Document large = creditNote(1, issuedAt, invoice(1, noon("2027-03-31"), KARNATAKA, largePhone()));
    Document small = creditNote(2, issuedAt, invoice(2, noon("2027-03-31"), UP, smallPhoneAtHome()));

    Gstr1 gstr1 = Gstr1.of(List.of(large, small), List.of(), ONE_LAKH);

    assertThat(gstr1.parts())
        .extracting(Gstr1.Part::section)
        .containsExactly(late ? Section.LATE : Section.CDNUR, late ? Section.LATE : Section.B2CS);
    assertThat(gstr1.others()).hasSize(late ? 0 : 1);
    assertThat(gstr1.goods()).hasSize(late ? 0 : 1);
    assertThat(gstr1.sumOf(Section.LATE).value()).isEqualTo(late ? -1_18_999_00 : 0);
    assertThat(gstr1.runs()).as("its number was used all the same").extracting(Gstr1.Run::count).containsExactly(2L);
  }

  /** T5: two sales in one row of table 7, and a row for each rate and each state. */
  @Test
  void otherSalesAreSummedByStateAndRate() {
    Gstr1 gstr1 =
        Gstr1.of(
            List.of(
                invoice(1, DECEMBER, KARNATAKA, smallPhone()),
                invoice(2, DECEMBER, KARNATAKA, smallPhone(), toAnotherState(Kind.GOODS, "8504", 500, 1, 105_00, 100_00)),
                invoice(3, DECEMBER, UP, smallPhoneAtHome()),
                invoice(4, DECEMBER, IndianState.DELHI, smallPhone())),
            List.of(),
            ONE_LAKH);

    assertThat(gstr1.others())
        .as("in the order of the states' numbers and then of the rates")
        .containsExactly(
            entry(new PlaceAndRate(IndianState.DELHI, 1800), new Amounts(999_00, 846_61, 152_39, 0, 0)),
            entry(new PlaceAndRate(UP, 1800), new Amounts(999_00, 846_61, 0, 76_20, 76_19)),
            entry(new PlaceAndRate(KARNATAKA, 500), new Amounts(105_00, 100_00, 5_00, 0, 0)),
            entry(new PlaceAndRate(KARNATAKA, 1800), new Amounts(1998_00, 1693_22, 304_78, 0, 0)));
  }

  /** T6: what was sold and came back in the same period leaves no row, and one odd paisa does. */
  @Test
  void aSumOfNothingHasNoRow() {
    Document sold = invoice(1, DECEMBER, KARNATAKA, smallPhone());

    Gstr1 gstr1 = Gstr1.of(List.of(sold, creditNote(1, DECEMBER, sold)), List.of(), ONE_LAKH);

    assertThat(gstr1.others()).isEmpty();
    assertThat(gstr1.goods()).isEmpty();
    assertThat(gstr1.parts()).as("both still stand in the list of documents").hasSize(2);

    // ₹999.01 has the same value without GST as ₹999.00, and one paisa more GST.
    Document other = invoice(2, noon("2026-11-10"), KARNATAKA, toAnotherState(Kind.GOODS, PHONES, 1800, 1, 999_01, 846_61));
    Gstr1 onePaisa = Gstr1.of(List.of(sold, creditNote(1, DECEMBER, other)), List.of(), ONE_LAKH);
    assertThat(onePaisa.others())
        .containsOnly(entry(new PlaceAndRate(KARNATAKA, 1800), new Amounts(-1, 0, -1, 0, 0)));
    assertThat(onePaisa.goods().values()).containsExactly(new Counted(0, new Amounts(-1, 0, -1, 0, 0)));
  }

  /** T7: a fee has no HSN code and no quantity, and each kind of fee has rows of its own. */
  @Test
  void feesStandByThemselvesInTheSummaryOfGoods() {
    Gstr1 gstr1 =
        Gstr1.of(
            List.of(
                invoice(
                    1,
                    DECEMBER,
                    KARNATAKA,
                    toAnotherState(Kind.GOODS, PHONES, 1800, 3, 2997_00, 2539_83),
                    toAnotherState(Kind.DELIVERY_FEE, null, 1800, 1, 49_00, 41_53),
                    toAnotherState(Kind.CASH_FEE, null, 1800, 1, 50_00, 42_37))),
            List.of(),
            ONE_LAKH);

    assertThat(gstr1.goods())
        .containsExactly(
            entry(
                new HsnAndRate(Kind.GOODS, PHONES, 1800), new Counted(3, new Amounts(2997_00, 2539_83, 457_17, 0, 0))),
            entry(
                new HsnAndRate(Kind.DELIVERY_FEE, null, 1800), new Counted(0, new Amounts(49_00, 41_53, 7_47, 0, 0))),
            entry(
                new HsnAndRate(Kind.CASH_FEE, null, 1800), new Counted(0, new Amounts(50_00, 42_37, 7_63, 0, 0))));
    assertThat(gstr1.others().values()).containsExactly(new Amounts(3096_00, 2623_73, 472_27, 0, 0));
  }

  /** T8: the numbers from the first to the last one, for each series, and a new row after a gap. */
  @Test
  void theNumbersThatWereUsedStandAsRunsWithoutAGap() {
    Document first = invoice(7, DECEMBER, UP, smallPhoneAtHome());
    Document second = invoice(8, DECEMBER, UP, smallPhoneAtHome());
    Document afterAGap = invoice(10, DECEMBER, UP, smallPhoneAtHome());
    // Its number follows the last invoice's, and it belongs to another series all the same.
    Document note = creditNote(11, DECEMBER, first);

    assertThat(Gstr1.of(List.of(first, second, afterAGap, note), List.of(), ONE_LAKH).runs())
        .containsExactly(new Gstr1.Run(first, second), new Gstr1.Run(afterAGap, afterAGap), new Gstr1.Run(note, note))
        .extracting(Gstr1.Run::count)
        .containsExactly(2L, 1L, 1L);
  }

  /**
   * #434 G2: the challans stand after the documents in runs of their own, a new one after a gap, and change no table of
   * sales. A challan whose number follows that of a credit note still belongs to another series.
   */
  @Test
  void theChallansHaveRunsOfTheirOwnAndNoSale() {
    Document first = invoice(7, DECEMBER, UP, smallPhoneAtHome());
    Document note = creditNote(3, DECEMBER, first);
    Challan one = challan(GSTIN, 4, DECEMBER, 846_61);
    Challan two = challan(GSTIN, 5, DECEMBER, 846_61);
    // Six and seven were issued in another period.
    Challan afterAGap = challan(GSTIN, 8, DECEMBER, 1_00_000_00);

    Gstr1 with = Gstr1.of(List.of(first, note), List.of(one, two, afterAGap), ONE_LAKH);
    Gstr1 without = Gstr1.of(List.of(first, note), List.of(), ONE_LAKH);

    assertThat(with.runs())
        .containsExactly(
            new Gstr1.Run(first, first),
            new Gstr1.Run(note, note),
            new Gstr1.Run(one, two),
            new Gstr1.Run(afterAGap, afterAGap))
        .extracting(Gstr1.Run::count)
        .containsExactly(1L, 1L, 2L, 1L);
    assertThat(with.parts()).isEqualTo(without.parts());
    assertThat(with.others()).isEqualTo(without.others());
    assertThat(with.goods()).isEqualTo(without.goods());
    assertThat(with.reported()).isEqualTo(without.reported());
  }

  /** T9: nothing issued. */
  @Test
  void aPeriodWithoutADocumentHasEmptyTables() {
    Gstr1 nothing = Gstr1.of(List.of(), List.of(), ONE_LAKH);

    assertThat(nothing.parts()).isEmpty();
    assertThat(nothing.others()).isEmpty();
    assertThat(nothing.goods()).isEmpty();
    assertThat(nothing.runs()).isEmpty();
    assertThat(nothing.reported()).isEqualTo(Amounts.NOTHING);
  }

  /** T10: one paisa between a document and its lines stops the export, whichever sum has it. */
  @ParameterizedTest
  @CsvSource({"1, 0, 0, 0, 0", "0, 1, 0, 0, 0", "0, 0, 1, 0, 0", "0, 0, 0, 1, 0", "0, 0, 0, 0, 1", "0, -1, 1, 0, 0"})
  void aDocumentThatDoesNotAddUpGivesNoTables(long value, long taxable, long igst, long cgst, long sgst) {
    Document right = invoice(1, DECEMBER, KARNATAKA, smallPhone());
    var wrong =
        new Document(
            right.kind(),
            right.gstin(),
            right.number(),
            right.running(),
            right.issuedAt(),
            right.sale(),
            right.shop(),
            right.placeOfSupply(),
            right.sums().plus(new Amounts(value, taxable, igst, cgst, sgst)),
            right.lines());

    assertThat(Gstr1.of(List.of(right), List.of(), ONE_LAKH).parts()).hasSize(1);
    assertThatThrownBy(() -> Gstr1.of(List.of(wrong), List.of(), ONE_LAKH))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining(GSTIN_OF_KARNATAKA)
        .hasMessageContaining("do not add up");
  }

  /** T11: a sum that does not fit into a number stops the export too, and never turns into another number. */
  @Test
  void aSumThatIsTooLargeIsRefused() {
    Document huge = invoice(1, DECEMBER, UP, inTheState(PHONES, 1800, 1, Long.MAX_VALUE, Long.MAX_VALUE));

    assertThatThrownBy(
            () -> Gstr1.of(List.of(huge, invoice(2, DECEMBER, UP, smallPhoneAtHome())), List.of(), ONE_LAKH))
        .isInstanceOf(ArithmeticException.class);
  }

  /** T11: each of the sums by itself, up and down. */
  @ParameterizedTest
  @CsvSource({"1, 0, 0, 0, 0", "0, 1, 0, 0, 0", "0, 0, 1, 0, 0", "0, 0, 0, 1, 0", "0, 0, 0, 0, 1"})
  void noSumTurnsIntoAnotherNumber(long value, long taxable, long igst, long cgst, long sgst) {
    long most = Long.MAX_VALUE;
    var one = new Amounts(value, taxable, igst, cgst, sgst);
    var largest = new Amounts(most * value, most * taxable, most * igst, most * cgst, most * sgst);

    assertThat(largest.plus(one.negated()).plus(one)).isEqualTo(largest);
    assertThatThrownBy(() -> largest.plus(one)).isInstanceOf(ArithmeticException.class);
    Amounts smallest = largest.negated().plus(one.negated());
    assertThatThrownBy(smallest::negated).isInstanceOf(ArithmeticException.class);
  }

  /** T12: many made-up months. The tables are always the invoices minus the credit notes, tax by tax. */
  @Test
  void everyMonthAddsUpToThePaisa() {
    var random = new Random(158);
    var seen = new EnumMap<Section, Integer>(Section.class);
    for (int month = 0; month < 300; month++) {
      var documents = new ArrayList<Document>();
      int invoices = random.nextInt(12);
      for (int running = 1; running <= invoices; running++) {
        documents.add(randomInvoice(random, running, noon("2027-12-10")));
      }
      int notes = random.nextInt(8);
      for (int running = 1; running <= notes; running++) {
        // Of this month, of the last year in which it still counts, or of one for which it comes too late.
        Instant sold = noon(List.of("2027-12-01", "2027-04-01", "2027-03-31").get(random.nextInt(3)));
        documents.add(creditNote(running, noon("2027-12-20"), randomInvoice(random, 500 + running, sold)));
      }

      Gstr1 gstr1 = Gstr1.of(documents, List.of(), ONE_LAKH);

      long[] net = new long[5];
      for (Document document : documents) {
        long sign = document.kind() == Document.Kind.INVOICE ? 1 : -1;
        Amounts sums = document.sums();
        net[0] += sign * sums.value();
        net[1] += sign * sums.taxable();
        net[2] += sign * sums.igst();
        net[3] += sign * sums.cgst();
        net[4] += sign * sums.sgst();
      }
      assertThat(gstr1.reported().plus(gstr1.sumOf(Section.LATE)))
          .isEqualTo(new Amounts(net[0], net[1], net[2], net[3], net[4]));
      assertThat(gstr1.sumOfGoods()).isEqualTo(gstr1.reported());
      gstr1.parts().forEach(part -> seen.merge(part.section(), 1, Integer::sum));
    }
    assertThat(seen).as("every kind of document was among them").containsOnlyKeys(Section.values());
  }

  private static Document randomInvoice(Random random, int running, Instant sold) {
    IndianState place = IndianState.values()[random.nextInt(IndianState.values().length)];
    var lines = new Document.Line[1 + random.nextInt(4)];
    for (int i = 0; i < lines.length; i++) {
      long value = 1 + random.nextLong(80_000_00);
      long taxable = random.nextLong(value + 1);
      int rate = List.of(500, 1800, 4000).get(random.nextInt(3));
      String hsn = List.of("8504", PHONES, "392690").get(random.nextInt(3));
      lines[i] =
          place == UP
              ? inTheState(hsn, rate, 1 + random.nextInt(5), value, taxable)
              : toAnotherState(Kind.GOODS, hsn, rate, 1 + random.nextInt(5), value, taxable);
    }
    return invoice(running, sold, place, lines);
  }

  private static List<Section> sectionsOf(Money limit, Document document) {
    return Gstr1.of(List.of(document), List.of(), limit).parts().stream().map(Gstr1.Part::section).toList();
  }
}
