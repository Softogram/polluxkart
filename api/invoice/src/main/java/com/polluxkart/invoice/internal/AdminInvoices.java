package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The issued invoices, the credit notes that took some of them back, and the delivery challans that sent the goods of
 * some again, for admins (#155, #157, #434). It only reads.
 */
@Service
public class AdminInvoices {

  private final InvoiceBook book;

  AdminInvoices(InvoiceBook book) {
    this.book = book;
  }

  /**
   * What to look for. Every part is optional, and all that are given must hold.
   *
   * @param number a part of the number of the invoice, of its credit note or of its challan, in any letters. {@code %}
   *     and {@code _} mean themselves
   * @param from the first day of the invoice, in India
   * @param to the last day, in India, which counts in full. Before {@code from}, nothing matches
   */
  public record Filter(@Nullable String number, @Nullable LocalDate from, @Nullable LocalDate to) {

    /** The days that a date can name here, so that no day overflows the moments of the database. */
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);

    private static final LocalDate LAST = LocalDate.of(9999, 12, 30);

    /** The first moment that matches: midnight in India at the start of {@code from}. Null for no {@code from}. */
    public @Nullable Instant since() {
      return from == null ? null : startInIndia(within(from));
    }

    /** The first moment that no longer matches: midnight in India after {@code to}. Null for no {@code to}. */
    public @Nullable Instant until() {
      return to == null ? null : startInIndia(within(to).plusDays(1));
    }

    private static Instant startInIndia(LocalDate day) {
      return day.atStartOfDay(FinancialYear.INDIA).toInstant();
    }

    private static LocalDate within(LocalDate day) {
      return day.isBefore(FIRST) ? FIRST : day.isAfter(LAST) ? LAST : day;
    }
  }

  /** @param total how many invoices match in all */
  public record Page(List<Listed> items, long total) {}

  /**
   * One invoice in the list. It names no person.
   *
   * @param total what the buyer pays, GST included
   * @param gst the CGST and SGST, or the IGST, inside the total
   * @param takenBack the credit note over the whole invoice, or null while the invoice stands
   * @param sentAgain the delivery challan with which its goods were sent again, or null until a replacement leaves
   */
  public record Listed(
      String number,
      Instant issuedAt,
      String orderNumber,
      IndianState placeOfSupply,
      Money total,
      Money gst,
      @Nullable TakenBack takenBack,
      @Nullable SentAgain sentAgain) {}

  /** @param late issued after the deadline until which the law lets it lower the tax, so the accountant decides */
  public record TakenBack(String number, Instant issuedAt, CreditNoteReason reason, boolean late) {}

  /** A delivery challan, such as DC/26-27/000001, and when it was issued. */
  public record SentAgain(String number, Instant issuedAt) {}

  /**
   * One page of the invoices that match, the newest first, with one query.
   *
   * @param page counts from 1. A page behind the last one has no items
   */
  public Page find(Filter filter, int page, int size) {
    return book.listed(filter, size, (long) (page - 1) * size);
  }
}
