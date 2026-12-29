package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An issued delivery challan with everything that its PDF says, read back from its own copies and from its invoice
 * (#434). So what changed since in the settings is not on it.
 *
 * @param shop the state in which the shop was registered when the challan was issued
 * @param seller the shop at that moment, which sends the goods. Its prefix is that of the challan
 * @param signature the picture that this challan carries, a JPEG
 * @param invoice the number of the invoice whose goods it sends again
 * @param buyer whom the goods go to, from that invoice
 * @param placeOfSupply the state that the goods go to, from that invoice
 * @param lines the goods of that invoice, the database compared them when the challan was issued
 * @param value the sum of their taxable values
 */
public record PrintedChallan(
    UUID id,
    String number,
    Instant issuedAt,
    IndianState shop,
    TaxSettings.Details seller,
    byte[] signature,
    String invoice,
    Instant invoiceIssuedAt,
    String orderNumber,
    IssueInvoice.Buyer buyer,
    IndianState placeOfSupply,
    List<Goods> lines,
    Money value) {

  /** @param position the one of the line on the invoice */
  public record Goods(int position, IssueInvoice.Product product, int quantity, Money taxable) {}
}
