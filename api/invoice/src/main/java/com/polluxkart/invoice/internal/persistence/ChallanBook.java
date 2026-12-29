package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The issued delivery challans and the numbers of each financial year (#434). It adds challans, and never changes one. */
@Repository
public class ChallanBook {

  private final JdbcClient database;

  ChallanBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * A challan to save.
   *
   * @param running its place in the year
   * @param shop the state in which the shop is registered at this moment
   * @param seller the shop at this moment, which sends the goods
   * @param signature the SHA-256 of the picture of the signature at this moment
   */
  public record NewChallan(
      OrderId order,
      String number,
      FinancialYear year,
      long running,
      Instant issuedAt,
      IndianState shop,
      TaxSettings.Details seller,
      String signature) {}

  /** How many challans the year has, which is also the number of its last one. */
  public long lastNumberOf(FinancialYear year) {
    return database
        .sql("SELECT coalesce(max(last_number), 0) FROM invoice.challan_sequences WHERE financial_year = :year")
        .param("year", year.begins())
        .query(Long.class)
        .single();
  }

  /** The challans of these orders, the oldest first. */
  public List<IssuedChallan> of(List<OrderId> orders) {
    // PostgreSQL refuses an empty list.
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(
            """
            SELECT i.order_id, c.number, c.issued_at, i.number AS invoice, i.issued_at AS invoice_issued_at,
                   c.taxable_paise
              FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id
             WHERE i.order_id IN (:orders) ORDER BY c.financial_year, c.sequence_number
            """)
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query((row, at) -> issued(row))
        .list();
  }

  private static IssuedChallan issued(ResultSet row) throws SQLException {
    return new IssuedChallan(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getString("number"),
        row.getTimestamp("issued_at").toInstant(),
        row.getString("invoice"),
        row.getTimestamp("invoice_issued_at").toInstant(),
        new Money(row.getLong("taxable_paise")));
  }

  /**
   * Saves the challan over the order's invoice, with its picture of the signature and a copy of each line of goods of
   * the invoice. The database counts it in its year, refuses any number but the next one, and compares every line with
   * the invoice. Call it in a transaction that holds the settings and the signature.
   *
   * @return the value of the goods, the sum of the taxable values of those lines
   */
  public Money save(NewChallan challan) {
    database
        .sql(
            """
            INSERT INTO invoice.signatures (sha256, picture)
            SELECT sha256, picture FROM invoice.store_signature WHERE sha256 = :sha256
            ON CONFLICT (sha256) DO NOTHING
            """)
        .param("sha256", challan.signature())
        .update();
    TaxSettings.Details seller = challan.seller();
    var saved =
        database
            .sql(
                """
                INSERT INTO invoice.challans (
                    invoice_id, number, financial_year, sequence_number, issued_at,
                    seller_legal_name, seller_gstin, seller_address_line1, seller_address_line2, seller_city,
                    seller_state, seller_pincode, signature_sha256, taxable_paise)
                SELECT i.id, :number, :year, :running, :issuedAt,
                       :legalName, :gstin, :line1, :line2, :city,
                       :state, :pincode, :signature,
                       (SELECT sum(line.taxable_paise) FROM invoice.invoice_lines line
                         WHERE line.invoice_id = i.id AND line.kind = 'GOODS')
                  FROM invoice.invoices i WHERE i.order_id = :order
                RETURNING id, taxable_paise
                """)
            .param("number", challan.number())
            .param("year", challan.year().begins())
            .param("running", challan.running())
            .param("issuedAt", Timestamp.from(challan.issuedAt()))
            .param("legalName", seller.legalName())
            .param("gstin", seller.gstin())
            .param("line1", seller.addressLine1())
            .param("line2", seller.addressLine2())
            .param("city", seller.city())
            .param("state", challan.shop().name())
            .param("pincode", seller.pincode())
            .param("signature", challan.signature())
            .param("order", challan.order().value())
            .query((row, at) -> new Saved(row.getObject("id", UUID.class), new Money(row.getLong("taxable_paise"))))
            .single();
    database
        .sql(
            """
            INSERT INTO invoice.challan_lines (
                challan_id, position, name, brand, choices, hsn_code, quantity, taxable_paise)
            SELECT :challan, position, name, brand, choices, hsn_code, quantity, taxable_paise
              FROM invoice.invoice_lines
             WHERE invoice_id = (SELECT invoice_id FROM invoice.challans WHERE id = :challan) AND kind = 'GOODS'
            """)
        .param("challan", saved.id())
        .update();
    return saved.value();
  }

  private record Saved(UUID id, Money value) {}
}
