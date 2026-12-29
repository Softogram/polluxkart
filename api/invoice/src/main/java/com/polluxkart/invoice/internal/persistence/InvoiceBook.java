package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.internal.AdminInvoices;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.invoice.internal.NewInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The issued invoices and the numbers of each financial year. It adds invoices, and never changes one. */
@Repository
public class InvoiceBook {

  private final JdbcClient database;

  InvoiceBook(JdbcClient database) {
    this.database = database;
  }

  /** How many invoices the year has, which is also the number of its last one. */
  public long lastNumberOf(FinancialYear year) {
    return database
        .sql(
            """
            SELECT coalesce(max(last_number), 0) FROM invoice.invoice_sequences WHERE financial_year = :year
            """)
        .param("year", year.begins())
        .query(Long.class)
        .single();
  }

  /** What every invoice of the year begins with, or null while it has none. */
  public @Nullable String prefixOf(FinancialYear year) {
    return database
        .sql("SELECT prefix FROM invoice.invoice_sequences WHERE financial_year = :year")
        .param("year", year.begins())
        .query(String.class)
        .optional()
        .orElse(null);
  }

  /** The invoices of these orders, the oldest first. */
  public List<IssuedInvoice> of(List<OrderId> orders) {
    // PostgreSQL refuses an empty list.
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(
            """
            SELECT order_id, number, issued_at, buyer_name, buyer_address_line1, buyer_address_line2, buyer_city,
                   buyer_state, buyer_pincode, total_paise
              FROM invoice.invoices WHERE order_id IN (:orders) ORDER BY financial_year, sequence_number
            """)
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query((row, at) -> issued(row))
        .list();
  }

  /** The invoices after this number, in the order of their numbers, at most this many. */
  public List<IssuedInvoice> after(@Nullable String number, int most) {
    return database
        .sql(
            """
            SELECT order_id, number, issued_at, buyer_name, buyer_address_line1, buyer_address_line2, buyer_city,
                   buyer_state, buyer_pincode, total_paise
              FROM invoice.invoices
             WHERE CAST(:after AS text) IS NULL
                OR (financial_year, sequence_number) > (
                       SELECT financial_year, sequence_number FROM invoice.invoices WHERE number = :after)
             ORDER BY financial_year, sequence_number
             LIMIT :most
            """)
        .param("after", number)
        .param("most", most)
        .query((row, at) -> issued(row))
        .list();
  }

  private static IssuedInvoice issued(ResultSet row) throws SQLException {
    return new IssuedInvoice(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getString("number"),
        row.getTimestamp("issued_at").toInstant(),
        new IssueInvoice.Buyer(
            row.getString("buyer_name"),
            row.getString("buyer_address_line1"),
            row.getString("buyer_address_line2"),
            row.getString("buyer_city"),
            IndianState.valueOf(row.getString("buyer_state")),
            row.getString("buyer_pincode")),
        new Money(row.getLong("total_paise")));
  }

  /**
   * Saves the invoice with its lines and its picture of the signature. The database counts it in its year, and refuses
   * any number but the next one. Call it in a transaction that holds the settings.
   */
  public void save(NewInvoice invoice) {
    database
        .sql(
            """
            INSERT INTO invoice.signatures (sha256, picture)
            SELECT sha256, picture FROM invoice.store_signature WHERE sha256 = :sha256
            ON CONFLICT (sha256) DO NOTHING
            """)
        .param("sha256", invoice.signature())
        .update();
    UUID id = saveInvoice(invoice);
    int position = 1;
    for (IssueInvoice.Line line : invoice.asked().lines()) {
      saveLine(id, position++, line);
    }
  }

  private UUID saveInvoice(NewInvoice invoice) {
    var seller = invoice.seller();
    var asked = invoice.asked();
    var buyer = asked.buyer();
    return database
        .sql(
            """
            INSERT INTO invoice.invoices (
                order_id, order_number, ordered_at, payment_method, number, financial_year, sequence_number, issued_at,
                seller_legal_name, seller_gstin, seller_address_line1, seller_address_line2, seller_city, seller_state,
                seller_pincode, signature_sha256,
                buyer_name, buyer_address_line1, buyer_address_line2, buyer_city, buyer_state, buyer_pincode,
                place_of_supply, discount_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise)
            VALUES (
                :order, :orderNumber, :orderedAt, :payment, :number, :year, :running, :issuedAt,
                :legalName, :gstin, :sellerLine1, :sellerLine2, :sellerCity, :sellerState,
                :sellerPincode, :signature,
                :buyerName, :buyerLine1, :buyerLine2, :buyerCity, :buyerState, :buyerPincode,
                :placeOfSupply, :discount, :total, :taxable, :cgst, :sgst, :igst)
            RETURNING id
            """)
        .param("order", asked.order().value())
        .param("orderNumber", asked.orderNumber())
        .param("orderedAt", Timestamp.from(asked.orderedAt()))
        .param("payment", asked.payment().name())
        .param("number", invoice.number())
        .param("year", invoice.year().begins())
        .param("running", invoice.running())
        .param("issuedAt", Timestamp.from(invoice.issuedAt()))
        .param("legalName", seller.legalName())
        .param("gstin", seller.gstin())
        .param("sellerLine1", seller.addressLine1())
        .param("sellerLine2", seller.addressLine2())
        .param("sellerCity", seller.city())
        .param("sellerState", asked.shop().name())
        .param("sellerPincode", seller.pincode())
        .param("signature", invoice.signature())
        .param("buyerName", buyer.name())
        .param("buyerLine1", buyer.line1())
        .param("buyerLine2", buyer.line2())
        .param("buyerCity", buyer.city())
        .param("buyerState", buyer.state().name())
        .param("buyerPincode", buyer.pincode())
        .param("placeOfSupply", asked.placeOfSupply().name())
        .param("discount", asked.discount().paise())
        .param("total", asked.total().paise())
        .param("taxable", asked.taxable().paise())
        .param("cgst", asked.cgst().paise())
        .param("sgst", asked.sgst().paise())
        .param("igst", asked.igst().paise())
        .query(UUID.class)
        .single();
  }

  private void saveLine(UUID invoice, int position, IssueInvoice.Line line) {
    var product = line.product();
    database
        .sql(
            """
            INSERT INTO invoice.invoice_lines (
                invoice_id, position, kind, name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity,
                amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise)
            VALUES (
                :invoice, :position, :kind, :name, :brand, :choices, :hsn, :rate, :price, :quantity,
                :amount, :discount, :taxable, :cgst, :sgst, :igst)
            """)
        .param("invoice", invoice)
        .param("position", position)
        .param("kind", line.kind().name())
        .param("name", product == null ? null : product.name())
        .param("brand", product == null ? null : product.brand())
        .param("choices", product == null ? null : product.choices())
        .param("hsn", product == null ? null : product.hsnCode())
        .param("rate", line.gstRateBps())
        .param("price", line.unitPrice().paise())
        .param("quantity", line.quantity())
        .param("amount", line.amount().paise())
        .param("discount", line.discount().paise())
        .param("taxable", line.taxable().paise())
        .param("cgst", line.cgst().paise())
        .param("sgst", line.sgst().paise())
        .param("igst", line.igst().paise())
        .update();
  }

  /**
   * One page of the invoices that match, the newest first, which is also the order of the numbers, each with the credit
   * note that took it back and the delivery challan that sent its goods again. The one statement
   * counts them and takes the page, so both always agree, and it gives one row also for a page without invoices, which
   * carries only the count. Each value of the filter is bound, never written into the statement.
   *
   * @param skipped how many invoices come before the page
   */
  public AdminInvoices.Page listed(AdminInvoices.Filter filter, int size, long skipped) {
    List<String> conditions = new ArrayList<>();
    Map<String, Object> values = new HashMap<>();
    if (filter.number() != null) {
      // A part of the number in any letters, where % and _ mean themselves.
      conditions.add(
          "(strpos(i.number, upper(:number)) > 0 OR strpos(note.number, upper(:number)) > 0"
              + " OR strpos(challan.number, upper(:number)) > 0)");
      values.put("number", filter.number());
    }
    Instant since = filter.since();
    if (since != null) {
      conditions.add("i.issued_at >= :since");
      values.put("since", Timestamp.from(since));
    }
    Instant until = filter.until();
    if (until != null) {
      conditions.add("i.issued_at < :until");
      values.put("until", Timestamp.from(until));
    }
    String where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
    List<Found> rows =
        database
            .sql(
                """
                WITH found AS (
                    SELECT i.number, i.financial_year, i.sequence_number, i.issued_at, i.order_number, i.place_of_supply,
                           i.total_paise, i.cgst_paise + i.sgst_paise + i.igst_paise AS gst_paise,
                           note.number AS note_number, note.issued_at AS note_issued_at, note.reason,
                           challan.number AS challan_number, challan.issued_at AS challan_issued_at
                      FROM invoice.invoices i
                           LEFT JOIN invoice.credit_notes note ON note.invoice_id = i.id
                           LEFT JOIN invoice.challans challan ON challan.invoice_id = i.id %s
                ), shown AS (
                    SELECT * FROM found ORDER BY financial_year DESC, sequence_number DESC LIMIT :size OFFSET :skipped
                )
                SELECT (SELECT count(*) FROM found) AS total, shown.*
                  FROM (VALUES (1)) AS one (n) LEFT JOIN shown ON true
                 ORDER BY shown.financial_year DESC, shown.sequence_number DESC
                """
                    .formatted(where))
            .params(values)
            .param("size", size)
            .param("skipped", skipped)
            .query((row, at) -> found(row))
            .list();
    return new AdminInvoices.Page(
        rows.stream().map(Found::invoice).filter(Objects::nonNull).toList(), rows.getFirst().total());
  }

  /** One row of a page: the count of all that match, and an invoice, or none on a page without one. */
  private record Found(long total, AdminInvoices.@Nullable Listed invoice) {}

  private static Found found(ResultSet row) throws SQLException {
    long total = row.getLong("total");
    if (row.getString("number") == null) {
      return new Found(total, null);
    }
    Instant issuedAt = row.getTimestamp("issued_at").toInstant();
    return new Found(
        total,
        new AdminInvoices.Listed(
            row.getString("number"),
            issuedAt,
            row.getString("order_number"),
            IndianState.valueOf(row.getString("place_of_supply")),
            new Money(row.getLong("total_paise")),
            new Money(row.getLong("gst_paise")),
            takenBack(row, issuedAt),
            sentAgain(row)));
  }

  private static AdminInvoices.@Nullable SentAgain sentAgain(ResultSet row) throws SQLException {
    String number = row.getString("challan_number");
    return number == null
        ? null
        : new AdminInvoices.SentAgain(number, row.getTimestamp("challan_issued_at").toInstant());
  }

  private static AdminInvoices.@Nullable TakenBack takenBack(ResultSet row, Instant invoiceIssuedAt)
      throws SQLException {
    String number = row.getString("note_number");
    if (number == null) {
      return null;
    }
    Instant issuedAt = row.getTimestamp("note_issued_at").toInstant();
    return new AdminInvoices.TakenBack(
        number,
        issuedAt,
        CreditNoteReason.valueOf(row.getString("reason")),
        FinancialYear.of(invoiceIssuedAt).isLateForACreditNote(issuedAt));
  }
}
