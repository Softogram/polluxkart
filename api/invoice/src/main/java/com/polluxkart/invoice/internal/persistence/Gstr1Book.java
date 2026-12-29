package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.gstr1.Amounts;
import com.polluxkart.invoice.internal.gstr1.Challan;
import com.polluxkart.invoice.internal.gstr1.Document;
import com.polluxkart.invoice.internal.gstr1.Period;
import com.polluxkart.shared.IndianState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the issued invoices, credit notes and delivery challans of a period for GSTR-1 (#158, #434). It never asks for a
 * person or a product.
 */
@Repository
public class Gstr1Book {

  private final JdbcClient database;

  Gstr1Book(JdbcClient database) {
    this.database = database;
  }

  /**
   * Every document that was issued in the period, the invoices first, each kind in the order of its numbers. It is one
   * query, so all of it comes from the same moment, also while the shop issues more.
   */
  public List<Document> issuedIn(Period period) {
    List<Row> rows =
        database
            .sql(
                """
                SELECT 0 AS of_kind, 'INVOICE' AS kind, i.number, i.sequence_number, i.issued_at,
                       i.number AS sale, i.issued_at AS sale_issued_at, i.total_paise AS sale_value,
                       i.seller_gstin, i.seller_state, i.place_of_supply,
                       i.total_paise, i.taxable_paise, i.igst_paise, i.cgst_paise, i.sgst_paise,
                       line.position, line.kind AS line_kind, line.hsn_code, line.gst_rate_bps, line.quantity,
                       line.amount_paise - line.discount_paise AS line_value, line.taxable_paise AS line_taxable,
                       line.igst_paise AS line_igst, line.cgst_paise AS line_cgst, line.sgst_paise AS line_sgst
                  FROM invoice.invoices i
                  JOIN invoice.invoice_lines line ON line.invoice_id = i.id
                 WHERE i.issued_at >= :since AND i.issued_at < :until
                UNION ALL
                SELECT 1, 'CREDIT_NOTE', note.number, note.sequence_number, note.issued_at,
                       i.number, i.issued_at, i.total_paise,
                       i.seller_gstin, i.seller_state, i.place_of_supply,
                       note.total_paise, note.taxable_paise, note.igst_paise, note.cgst_paise, note.sgst_paise,
                       line.position, line.kind, line.hsn_code, line.gst_rate_bps, line.quantity,
                       line.amount_paise - line.discount_paise, line.taxable_paise,
                       line.igst_paise, line.cgst_paise, line.sgst_paise
                  FROM invoice.credit_notes note
                  JOIN invoice.invoices i ON i.id = note.invoice_id
                  JOIN invoice.credit_note_lines line ON line.credit_note_id = note.id
                 WHERE note.issued_at >= :since AND note.issued_at < :until
                 ORDER BY of_kind, sequence_number, position
                """)
            .param("since", Timestamp.from(period.since()))
            .param("until", Timestamp.from(period.until()))
            .query((row, at) -> new Row(withoutLines(row), line(row)))
            .list();
    // No number names two documents, because no invoice begins with the prefix of the credit notes.
    var documents = new LinkedHashMap<String, Document>();
    for (Row row : rows) {
      documents.computeIfAbsent(row.document().number(), number -> row.document()).lines().add(row.line());
    }
    return List.copyOf(documents.values());
  }

  /**
   * Every delivery challan that was issued in the period, in the order of their numbers (#434). They count in table 13
   * only, and nothing that the other tables count, so they need not be read at the same moment as the documents.
   */
  public List<Challan> challansIn(Period period) {
    return database
        .sql(
            """
            SELECT seller_gstin, number, sequence_number, issued_at, taxable_paise
              FROM invoice.challans
             WHERE issued_at >= :since AND issued_at < :until
             ORDER BY sequence_number
            """)
        .param("since", Timestamp.from(period.since()))
        .param("until", Timestamp.from(period.until()))
        .query(
            (row, at) ->
                new Challan(
                    row.getString("seller_gstin"),
                    row.getString("number"),
                    row.getLong("sequence_number"),
                    row.getTimestamp("issued_at").toInstant(),
                    row.getLong("taxable_paise")))
        .list();
  }

  private record Row(Document document, Document.Line line) {}

  private static Document withoutLines(ResultSet row) throws SQLException {
    return new Document(
        Document.Kind.valueOf(row.getString("kind")),
        row.getString("seller_gstin"),
        row.getString("number"),
        row.getLong("sequence_number"),
        row.getTimestamp("issued_at").toInstant(),
        new Document.Sale(
            row.getString("sale"), row.getTimestamp("sale_issued_at").toInstant(), row.getLong("sale_value")),
        IndianState.valueOf(row.getString("seller_state")),
        IndianState.valueOf(row.getString("place_of_supply")),
        new Amounts(
            row.getLong("total_paise"),
            row.getLong("taxable_paise"),
            row.getLong("igst_paise"),
            row.getLong("cgst_paise"),
            row.getLong("sgst_paise")),
        new ArrayList<>());
  }

  private static Document.Line line(ResultSet row) throws SQLException {
    return new Document.Line(
        IssueInvoice.Kind.valueOf(row.getString("line_kind")),
        row.getString("hsn_code"),
        row.getInt("gst_rate_bps"),
        row.getInt("quantity"),
        new Amounts(
            row.getLong("line_value"),
            row.getLong("line_taxable"),
            row.getLong("line_igst"),
            row.getLong("line_cgst"),
            row.getLong("line_sgst")));
  }
}
