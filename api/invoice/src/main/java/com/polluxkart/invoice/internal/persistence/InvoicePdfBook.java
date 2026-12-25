package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.PrintedInvoice;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which file holds the PDF of an invoice, and everything that such a PDF says (#156). */
@Repository
public class InvoicePdfBook {

  private static final String FOUND =
      """
      SELECT i.id, i.number, p.sha256
        FROM invoice.invoices i LEFT JOIN invoice.invoice_pdfs p ON p.invoice_id = i.id
      """;

  private final JdbcClient database;

  InvoicePdfBook(JdbcClient database) {
    this.database = database;
  }

  /** @param sha256 of its PDF. Null while it has none */
  public record Found(UUID invoice, String number, @Nullable String sha256) {}

  public Optional<Found> of(OrderId order) {
    return database.sql(FOUND + "WHERE i.order_id = :order").param("order", order.value()).query(this::found).optional();
  }

  public Optional<Found> numbered(String number) {
    return database.sql(FOUND + "WHERE i.number = :number").param("number", number).query(this::found).optional();
  }

  private Found found(ResultSet row, int at) throws SQLException {
    return new Found(row.getObject("id", UUID.class), row.getString("number"), row.getString("sha256"));
  }

  /**
   * Writes down which file holds the PDF. The first one stays.
   *
   * @return the SHA-256 of the one that holds
   */
  public String save(UUID invoice, String sha256, Instant storedAt) {
    database
        .sql(
            """
            INSERT INTO invoice.invoice_pdfs (invoice_id, sha256, stored_at) VALUES (:invoice, :sha256, :storedAt)
            ON CONFLICT (invoice_id) DO NOTHING
            """)
        .param("invoice", invoice)
        .param("sha256", sha256)
        .param("storedAt", Timestamp.from(storedAt))
        .update();
    return database
        .sql("SELECT sha256 FROM invoice.invoice_pdfs WHERE invoice_id = :invoice")
        .param("invoice", invoice)
        .query(String.class)
        .single();
  }

  /** The invoice with its lines and its picture of the signature. None of them ever changes. */
  public PrintedInvoice printed(UUID invoice) {
    List<IssueInvoice.Line> lines =
        database
            .sql("SELECT * FROM invoice.invoice_lines WHERE invoice_id = :invoice ORDER BY position")
            .param("invoice", invoice)
            .query((row, at) -> line(row))
            .list();
    return database
        .sql(
            """
            SELECT i.*, s.picture
              FROM invoice.invoices i JOIN invoice.signatures s ON s.sha256 = i.signature_sha256
             WHERE i.id = :invoice
            """)
        .param("invoice", invoice)
        .query((row, at) -> printed(row, lines))
        .single();
  }

  private static IssueInvoice.Line line(ResultSet row) throws SQLException {
    var kind = IssueInvoice.Kind.valueOf(row.getString("kind"));
    return new IssueInvoice.Line(
        kind,
        kind == IssueInvoice.Kind.GOODS
            ? new IssueInvoice.Product(
                row.getString("name"), row.getString("brand"), row.getString("choices"), row.getString("hsn_code"))
            : null,
        row.getInt("gst_rate_bps"),
        money(row, "unit_price_paise"),
        row.getInt("quantity"),
        money(row, "amount_paise"),
        money(row, "discount_paise"),
        money(row, "taxable_paise"),
        money(row, "cgst_paise"),
        money(row, "sgst_paise"),
        money(row, "igst_paise"));
  }

  private static PrintedInvoice printed(ResultSet row, List<IssueInvoice.Line> lines) throws SQLException {
    String number = row.getString("number");
    return new PrintedInvoice(
        row.getObject("id", UUID.class),
        number,
        row.getTimestamp("issued_at").toInstant(),
        new TaxSettings.Details(
            row.getString("seller_legal_name"),
            row.getString("seller_gstin"),
            row.getString("seller_address_line1"),
            row.getString("seller_address_line2"),
            row.getString("seller_city"),
            row.getString("seller_pincode"),
            number.substring(0, number.indexOf('/'))),
        Objects.requireNonNull(row.getBytes("picture")),
        new IssueInvoice(
            new OrderId(row.getObject("order_id", UUID.class)),
            row.getString("order_number"),
            row.getTimestamp("ordered_at").toInstant(),
            IssueInvoice.Payment.valueOf(row.getString("payment_method")),
            new IssueInvoice.Buyer(
                row.getString("buyer_name"),
                row.getString("buyer_address_line1"),
                row.getString("buyer_address_line2"),
                row.getString("buyer_city"),
                IndianState.valueOf(row.getString("buyer_state")),
                row.getString("buyer_pincode")),
            IndianState.valueOf(row.getString("seller_state")),
            IndianState.valueOf(row.getString("place_of_supply")),
            lines,
            money(row, "discount_paise"),
            money(row, "total_paise"),
            money(row, "taxable_paise"),
            money(row, "cgst_paise"),
            money(row, "sgst_paise"),
            money(row, "igst_paise")));
  }

  private static Money money(ResultSet row, String column) throws SQLException {
    return new Money(row.getLong(column));
  }
}
