package com.polluxkart.invoice.internal.gstr1;

import static java.util.Comparator.comparing;
import static java.util.Comparator.naturalOrder;
import static java.util.Comparator.nullsLast;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * The tables of GSTR-1 over the documents of one GSTIN and one period. It works no tax out: every amount is a sum of
 * those that stand on the documents. What a credit note takes back is below zero everywhere here.
 *
 * @param parts every document, once for each GST rate in it
 * @param others table 7: the sales that are not listed one by one, minus what came back of them
 * @param goods table 12: the same sales as in tables 5, 7 and 9B, by the kind of goods
 * @param runs table 13: the numbers that were used, also those of the delivery challans
 */
record Gstr1(
    List<Part> parts,
    SortedMap<PlaceAndRate, Amounts> others,
    SortedMap<HsnAndRate, Counted> goods,
    List<Run> runs) {

  /** Where a document counts. */
  enum Section {
    /** Table 5: a large sale to another state, listed by itself. */
    B2CL,
    /** Table 7: every other sale, and what came back of them. */
    B2CS,
    /** Table 9B: a credit note over a sale of table 5, listed by itself. */
    CDNUR,
    /** A credit note after the law's deadline. It lowers no tax any more, so it stands in no table. */
    LATE;

    /** @param largeAbove a sale to another state is listed by itself when it is above this, GST included */
    static Section of(Document document, Money largeAbove) {
      Document.Sale sale = document.sale();
      if (document.kind() == Document.Kind.CREDIT_NOTE
          && FinancialYear.of(sale.issuedAt()).isLateForACreditNote(document.issuedAt())) {
        return LATE;
      }
      if (document.shop() == document.placeOfSupply() || sale.value() <= largeAbove.paise()) {
        return B2CS;
      }
      return document.kind() == Document.Kind.INVOICE ? B2CL : CDNUR;
    }
  }

  /** What one GST rate has in one document. */
  record Part(Document document, Section section, int rateBps, Amounts amounts) {}

  record PlaceAndRate(IndianState place, int rateBps) implements Comparable<PlaceAndRate> {

    private static final Comparator<PlaceAndRate> ORDER =
        comparing((PlaceAndRate row) -> row.place().gstCode()).thenComparing(PlaceAndRate::rateBps);

    @Override
    public int compareTo(PlaceAndRate other) {
      return ORDER.compare(this, other);
    }
  }

  /** @param hsn null for a fee, which has none */
  record HsnAndRate(IssueInvoice.Kind kind, @Nullable String hsn, int rateBps) implements Comparable<HsnAndRate> {

    private static final Comparator<HsnAndRate> ORDER =
        comparing(HsnAndRate::kind)
            .thenComparing(HsnAndRate::hsn, nullsLast(naturalOrder()))
            .thenComparing(HsnAndRate::rateBps);

    @Override
    public int compareTo(HsnAndRate other) {
      return ORDER.compare(this, other);
    }
  }

  /** @param quantity how many were sold, minus those that came back */
  record Counted(long quantity, Amounts amounts) {

    Counted plus(Counted other) {
      return new Counted(Math.addExact(quantity, other.quantity), amounts.plus(other.amounts));
    }
  }

  /** Papers of one kind whose numbers follow one another without a gap. */
  record Run(Numbered first, Numbered last) {

    long count() {
      return last.running() - first.running() + 1;
    }
  }

  /**
   * @param documents of one GSTIN and one period, the invoices first, each kind in the order of its numbers
   * @param challans of the same GSTIN and period, in the order of their numbers. They count only in table 13
   * @throws IllegalStateException when the tables do not add up to the documents. A wrong return is worse than none
   */
  static Gstr1 of(List<Document> documents, List<Challan> challans, Money largeAbove) {
    var parts = new ArrayList<Part>();
    var others = new TreeMap<PlaceAndRate, Amounts>();
    var goods = new TreeMap<HsnAndRate, Counted>();
    var runs = new ArrayList<Run>();
    for (Document document : documents) {
      Section section = Section.of(document, largeAbove);
      var byRate = new TreeMap<Integer, Amounts>();
      for (Document.Line line : document.lines()) {
        Amounts amounts = document.signed(line.amounts());
        byRate.merge(line.rateBps(), amounts, Amounts::plus);
        if (section != Section.LATE) {
          // A fee is no goods, so it has no quantity.
          long pieces = line.kind() == IssueInvoice.Kind.GOODS ? line.quantity() : 0;
          goods.merge(
              new HsnAndRate(line.kind(), line.hsn(), line.rateBps()),
              new Counted(document.kind() == Document.Kind.INVOICE ? pieces : -pieces, amounts),
              Counted::plus);
        }
      }
      byRate.forEach(
          (rate, amounts) -> {
            parts.add(new Part(document, section, rate, amounts));
            if (section == Section.B2CS) {
              others.merge(new PlaceAndRate(document.placeOfSupply(), rate), amounts, Amounts::plus);
            }
          });
      add(runs, document);
    }
    for (Challan challan : challans) {
      add(runs, challan);
    }
    // Everything that was sold there came back in the same period, so there is nothing to report.
    others.values().removeIf(Amounts.NOTHING::equals);
    goods.values().removeIf(new Counted(0, Amounts.NOTHING)::equals);
    var made = new Gstr1(List.copyOf(parts), others, goods, List.copyOf(runs));
    made.refuseUnlessItAddsUpTo(documents);
    return made;
  }

  private static void add(List<Run> runs, Numbered paper) {
    Run latest = runs.isEmpty() ? null : runs.getLast();
    if (latest != null
        && latest.last().nature() == paper.nature()
        && latest.last().running() + 1 == paper.running()) {
      runs.set(runs.size() - 1, new Run(latest.first(), paper));
    } else {
      runs.add(new Run(paper, paper));
    }
  }

  /** The documents carry their sums, and the tables come from the lines. So a mistake in either shows here. */
  private void refuseUnlessItAddsUpTo(List<Document> documents) {
    Amounts issued = sum(documents.stream().map(document -> document.signed(document.sums())).toList());
    if (!issued.equals(reported().plus(sumOf(Section.LATE)))) {
      throw new IllegalStateException("tables 5, 7 and 9B of GSTR-1 do not add up to the invoices and credit notes");
    }
    if (!reported().equals(sumOfGoods())) {
      throw new IllegalStateException("table 12 of GSTR-1 does not add up to tables 5, 7 and 9B");
    }
  }

  /** Tables 5, 7 and 9B together. */
  Amounts reported() {
    return sumOf(Section.B2CL).plus(sumOf(Section.B2CS)).plus(sumOf(Section.CDNUR));
  }

  /** What stands in this table, or the late credit notes. */
  Amounts sumOf(Section section) {
    return section == Section.B2CS
        ? sum(others.values())
        : sum(parts.stream().filter(part -> part.section() == section).map(Part::amounts).toList());
  }

  Amounts sumOfGoods() {
    return sum(goods.values().stream().map(Counted::amounts).toList());
  }

  static Amounts sum(Collection<Amounts> all) {
    return all.stream().reduce(Amounts.NOTHING, Amounts::plus);
  }
}
