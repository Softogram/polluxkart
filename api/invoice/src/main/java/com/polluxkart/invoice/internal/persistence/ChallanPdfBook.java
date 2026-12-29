package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.PrintedChallan;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which file holds the PDF of a delivery challan, and everything that such a PDF says (#434). */
@Repository
public class ChallanPdfBook implements PdfBook {

  private static final String FOUND =
      """
      SELECT c.id, c.number, p.sha256
        FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id
             LEFT JOIN invoice.challan_pdfs p ON p.challan_id = c.id
      """;

  private final JdbcClient database;

  ChallanPdfBook(JdbcClient database) {
    this.database = database;
  }

  @Override
  public Optional<Found> of(OrderId order) {
    return database
        .sql(FOUND + "WHERE i.order_id = :order")
        .param("order", order.value())
        .query(InvoicePdfBook::found)
        .optional();
  }

  @Override
  public Optional<Found> numbered(String number) {
    return database
        .sql(FOUND + "WHERE c.number = :number")
        .param("number", number)
        .query(InvoicePdfBook::found)
        .optional();
  }

  @Override
  public String save(UUID challan, String sha256, Instant storedAt) {
    database
        .sql(
            """
            INSERT INTO invoice.challan_pdfs (challan_id, sha256, stored_at) VALUES (:challan, :sha256, :storedAt)
            ON CONFLICT (challan_id) DO NOTHING
            """)
        .param("challan", challan)
        .param("sha256", sha256)
        .param("storedAt", Timestamp.from(storedAt))
        .update();
    return database
        .sql("SELECT sha256 FROM invoice.challan_pdfs WHERE challan_id = :challan")
        .param("challan", challan)
        .query(String.class)
        .single();
  }

  /** The challan with its lines and its picture, and what it takes of its invoice. None of them ever changes. */
  public PrintedChallan printed(UUID challan) {
    List<PrintedChallan.Goods> lines =
        database
            .sql("SELECT * FROM invoice.challan_lines WHERE challan_id = :challan ORDER BY position")
            .param("challan", challan)
            .query(
                (row, at) ->
                    new PrintedChallan.Goods(
                        row.getInt("position"),
                        new IssueInvoice.Product(
                            row.getString("name"),
                            row.getString("brand"),
                            row.getString("choices"),
                            row.getString("hsn_code")),
                        row.getInt("quantity"),
                        InvoicePdfBook.money(row, "taxable_paise")))
            .list();
    return database
        .sql(
            """
            SELECT c.*, s.picture, i.number AS invoice, i.issued_at AS invoice_issued_at, i.order_number,
                   i.buyer_name, i.buyer_address_line1, i.buyer_address_line2, i.buyer_city, i.buyer_state,
                   i.buyer_pincode, i.place_of_supply
              FROM invoice.challans c
                   JOIN invoice.invoices i ON i.id = c.invoice_id
                   JOIN invoice.signatures s ON s.sha256 = c.signature_sha256
             WHERE c.id = :challan
            """)
        .param("challan", challan)
        .query((row, at) -> printed(row, lines))
        .single();
  }

  private static PrintedChallan printed(ResultSet row, List<PrintedChallan.Goods> lines) throws SQLException {
    String number = row.getString("number");
    return new PrintedChallan(
        row.getObject("id", UUID.class),
        number,
        row.getTimestamp("issued_at").toInstant(),
        IndianState.valueOf(row.getString("seller_state")),
        new TaxSettings.Details(
            row.getString("seller_legal_name"),
            row.getString("seller_gstin"),
            row.getString("seller_address_line1"),
            row.getString("seller_address_line2"),
            row.getString("seller_city"),
            row.getString("seller_pincode"),
            number.substring(0, number.indexOf('/'))),
        Objects.requireNonNull(row.getBytes("picture")),
        row.getString("invoice"),
        row.getTimestamp("invoice_issued_at").toInstant(),
        row.getString("order_number"),
        new IssueInvoice.Buyer(
            row.getString("buyer_name"),
            row.getString("buyer_address_line1"),
            row.getString("buyer_address_line2"),
            row.getString("buyer_city"),
            IndianState.valueOf(row.getString("buyer_state")),
            row.getString("buyer_pincode")),
        IndianState.valueOf(row.getString("place_of_supply")),
        lines,
        InvoicePdfBook.money(row, "taxable_paise"));
  }
}
