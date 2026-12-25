package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The issued credit notes and the numbers of each financial year. It adds credit notes, and never changes one. */
@Repository
public class CreditNoteBook {

  private final JdbcClient database;

  CreditNoteBook(JdbcClient database) {
    this.database = database;
  }

  /** How many credit notes the year has, which is also the number of its last one. */
  public long lastNumberOf(FinancialYear year) {
    return database
        .sql(
            """
            SELECT coalesce(max(last_number), 0) FROM invoice.credit_note_sequences WHERE financial_year = :year
            """)
        .param("year", year.begins())
        .query(Long.class)
        .single();
  }

  /** The credit notes of these orders, the oldest first. */
  public List<IssuedCreditNote> of(List<OrderId> orders) {
    // PostgreSQL refuses an empty list.
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(
            """
            SELECT i.order_id, note.number, note.issued_at, i.number AS invoice, i.issued_at AS invoice_issued_at,
                   note.reason, note.total_paise
              FROM invoice.credit_notes note JOIN invoice.invoices i ON i.id = note.invoice_id
             WHERE i.order_id IN (:orders) ORDER BY note.financial_year, note.sequence_number
            """)
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query((row, at) -> issued(row))
        .list();
  }

  private static IssuedCreditNote issued(ResultSet row) throws SQLException {
    return new IssuedCreditNote(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getString("number"),
        row.getTimestamp("issued_at").toInstant(),
        row.getString("invoice"),
        row.getTimestamp("invoice_issued_at").toInstant(),
        CreditNoteReason.valueOf(row.getString("reason")),
        new Money(row.getLong("total_paise")));
  }

  /**
   * Saves the credit note over the order's invoice, with a copy of its sums and its lines. The database counts it in
   * its year, refuses any number but the next one, and compares every amount with the invoice. Call it in a transaction
   * that holds the settings.
   *
   * @param running its place in the year
   */
  public void save(IssuedCreditNote note, FinancialYear year, long running) {
    UUID id =
        database
            .sql(
                """
                INSERT INTO invoice.credit_notes (
                    invoice_id, number, financial_year, sequence_number, issued_at, reason,
                    discount_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise)
                SELECT id, :number, :year, :running, :issuedAt, :reason,
                       discount_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise
                  FROM invoice.invoices WHERE order_id = :order
                RETURNING id
                """)
            .param("number", note.number())
            .param("year", year.begins())
            .param("running", running)
            .param("issuedAt", Timestamp.from(note.issuedAt()))
            .param("reason", note.reason().name())
            .param("order", note.order().value())
            .query(UUID.class)
            .single();
    database
        .sql(
            """
            INSERT INTO invoice.credit_note_lines (
                credit_note_id, position, kind, name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity,
                amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise)
            SELECT :note, position, kind, name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity,
                   amount_paise, line.discount_paise, line.taxable_paise, line.cgst_paise, line.sgst_paise, line.igst_paise
              FROM invoice.invoice_lines line JOIN invoice.invoices i ON i.id = line.invoice_id
             WHERE i.order_id = :order
            """)
        .param("note", id)
        .param("order", note.order().value())
        .update();
  }
}
