package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.PrintedCreditNote;
import com.polluxkart.invoice.internal.PrintedInvoice;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which file holds the PDF of a credit note, and everything that such a PDF says (#388). */
@Repository
public class CreditNotePdfBook implements PdfBook {

  private static final String FOUND =
      """
      SELECT note.id, note.number, p.sha256
        FROM invoice.credit_notes note JOIN invoice.invoices i ON i.id = note.invoice_id
             LEFT JOIN invoice.credit_note_pdfs p ON p.credit_note_id = note.id
      """;

  private final JdbcClient database;
  private final InvoicePdfBook invoices;

  CreditNotePdfBook(JdbcClient database, InvoicePdfBook invoices) {
    this.database = database;
    this.invoices = invoices;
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
        .sql(FOUND + "WHERE note.number = :number")
        .param("number", number)
        .query(InvoicePdfBook::found)
        .optional();
  }

  @Override
  public String save(UUID creditNote, String sha256, Instant storedAt) {
    database
        .sql(
            """
            INSERT INTO invoice.credit_note_pdfs (credit_note_id, sha256, stored_at)
            VALUES (:creditNote, :sha256, :storedAt)
            ON CONFLICT (credit_note_id) DO NOTHING
            """)
        .param("creditNote", creditNote)
        .param("sha256", sha256)
        .param("storedAt", Timestamp.from(storedAt))
        .update();
    return database
        .sql("SELECT sha256 FROM invoice.credit_note_pdfs WHERE credit_note_id = :creditNote")
        .param("creditNote", creditNote)
        .query(String.class)
        .single();
  }

  /** The credit note with its lines, and the invoice that it takes back. None of them ever changes. */
  public PrintedCreditNote printed(UUID creditNote) {
    PrintedInvoice invoice =
        invoices.printed(
            database
                .sql("SELECT invoice_id FROM invoice.credit_notes WHERE id = :creditNote")
                .param("creditNote", creditNote)
                .query(UUID.class)
                .single());
    List<IssueInvoice.Line> lines =
        database
            .sql("SELECT * FROM invoice.credit_note_lines WHERE credit_note_id = :creditNote ORDER BY position")
            .param("creditNote", creditNote)
            .query((row, at) -> InvoicePdfBook.line(row))
            .list();
    return database
        .sql("SELECT * FROM invoice.credit_notes WHERE id = :creditNote")
        .param("creditNote", creditNote)
        .query((row, at) -> printed(row, lines, invoice))
        .single();
  }

  private static PrintedCreditNote printed(ResultSet row, List<IssueInvoice.Line> lines, PrintedInvoice invoice)
      throws SQLException {
    IssueInvoice asked = invoice.asked();
    return new PrintedCreditNote(
        row.getObject("id", UUID.class),
        row.getString("number"),
        row.getTimestamp("issued_at").toInstant(),
        CreditNoteReason.valueOf(row.getString("reason")),
        new PrintedInvoice(
            invoice.id(),
            invoice.number(),
            invoice.issuedAt(),
            invoice.seller(),
            invoice.signature(),
            new IssueInvoice(
                asked.order(),
                asked.orderNumber(),
                asked.orderedAt(),
                asked.payment(),
                asked.buyer(),
                asked.shop(),
                asked.placeOfSupply(),
                lines,
                InvoicePdfBook.money(row, "discount_paise"),
                InvoicePdfBook.money(row, "total_paise"),
                InvoicePdfBook.money(row, "taxable_paise"),
                InvoicePdfBook.money(row, "cgst_paise"),
                InvoicePdfBook.money(row, "sgst_paise"),
                InvoicePdfBook.money(row, "igst_paise"))));
  }
}
