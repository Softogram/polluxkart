package com.polluxkart.invoice.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * A delivery challan that was issued: the GST paper that goes with a replacement, goods sent again at no charge in
 * place of goods sold on an invoice (#434). It is no sale and carries no GST. Nothing changes it any more.
 *
 * @param number such as DC/26-27/000001, at most 16 signs
 * @param issuedAt its date is the day of this moment in India
 * @param invoice the number of the invoice whose goods it sends again, such as PK/26-27/000123
 * @param invoiceIssuedAt when that invoice was issued
 * @param value the taxable value of the goods on that invoice, to the paisa. Nobody pays it
 */
public record IssuedChallan(
    OrderId order, String number, Instant issuedAt, String invoice, Instant invoiceIssuedAt, Money value) {

  public IssuedChallan {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
    Objects.requireNonNull(invoice, "invoice");
    Objects.requireNonNull(invoiceIssuedAt, "invoiceIssuedAt");
    Objects.requireNonNull(value, "value");
  }
}
