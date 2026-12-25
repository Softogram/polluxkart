package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** The issued invoices, for admins (#155). It only reads: nobody changes an invoice. */
@Service
public class AdminInvoices {

  private final InvoiceBook book;

  AdminInvoices(InvoiceBook book) {
    this.book = book;
  }

  /**
   * What to look for. Every part is optional, and all that are given must hold.
   *
   * @param number a part of the invoice's number, in any letters. {@code %} and {@code _} mean themselves
   * @param from the first day, in India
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
   */
  public record Listed(
      String number, Instant issuedAt, String orderNumber, IndianState placeOfSupply, Money total, Money gst) {}

  /**
   * One page of the invoices that match, the newest first, with one query.
   *
   * @param page counts from 1. A page behind the last one has no items
   */
  public Page find(Filter filter, int page, int size) {
    return book.listed(filter, size, (long) (page - 1) * size);
  }
}
