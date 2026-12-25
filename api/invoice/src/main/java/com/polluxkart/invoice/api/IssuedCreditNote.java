package com.polluxkart.invoice.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * A credit note that was issued: the GST paper that takes a whole invoice back. Nothing changes it any more.
 *
 * @param number such as CN/26-27/000012, at most 16 signs
 * @param issuedAt its date is the day of this moment in India
 * @param invoice the number of the invoice that it takes back, such as PK/26-27/000123
 * @param invoiceIssuedAt when that invoice was issued
 * @param total what the invoice asked of the buyer, GST included, to the paisa
 */
public record IssuedCreditNote(
    OrderId order,
    String number,
    Instant issuedAt,
    String invoice,
    Instant invoiceIssuedAt,
    CreditNoteReason reason,
    Money total) {

  public IssuedCreditNote {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
    Objects.requireNonNull(invoice, "invoice");
    Objects.requireNonNull(invoiceIssuedAt, "invoiceIssuedAt");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(total, "total");
  }
}
