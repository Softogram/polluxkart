package com.polluxkart.invoice.internal.gstr1;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.shared.IndianState;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * An issued invoice or credit note with what GSTR-1 wants of it. It names no person and no product: the return needs
 * neither, and a spreadsheet would run a name that begins with {@code =} as a formula.
 *
 * @param gstin the one that the shop had when it issued the invoice
 * @param running its place in the numbers of its financial year
 * @param sale the invoice that a credit note takes back, and for an invoice itself
 * @param sums as they stand on it, so never below zero
 * @param lines what the sums are made of
 */
public record Document(
    Kind kind,
    String gstin,
    String number,
    long running,
    Instant issuedAt,
    Sale sale,
    IndianState shop,
    IndianState placeOfSupply,
    Amounts sums,
    List<Line> lines)
    implements Numbered {

  /** In the order in which every list names them. */
  public enum Kind {
    INVOICE,
    CREDIT_NOTE
  }

  /** @param value what the buyer paid in paise, GST included */
  public record Sale(String number, Instant issuedAt, long value) {}

  /**
   * @param hsn null for a fee, which has none
   * @param amounts never below zero
   */
  public record Line(IssueInvoice.Kind kind, @Nullable String hsn, int rateBps, int quantity, Amounts amounts) {}

  @Override
  public Nature nature() {
    return kind == Kind.INVOICE ? Nature.INVOICES : Nature.CREDIT_NOTES;
  }

  /** What it adds to the sales of its period, so the opposite of these amounts for a credit note. */
  Amounts signed(Amounts amounts) {
    return kind == Kind.INVOICE ? amounts : amounts.negated();
  }
}
