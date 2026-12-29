package com.polluxkart.invoice;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** What the shipping will ask invoice for a saved order whose goods have one GST rate (#149). */
public final class OrderToInvoice {

  private OrderToInvoice() {}

  /**
   * How far the event that makes the PDF of this order's invoice is, such as COMPLETED or FAILED (#156). A test that
   * changes the stored file waits for COMPLETED first. The event's own run may still be on its way, also after a
   * download, and would put the first file back.
   */
  public static String pdfEventOf(JdbcTemplate database, OrderId order) {
    return eventOf(database, "invoice.make_pdf", order);
  }

  /** The same for the event that makes the PDF of this order's credit note (#388). */
  public static String creditNotePdfEventOf(JdbcTemplate database, OrderId order) {
    return eventOf(database, "invoice.make_credit_note_pdf", order);
  }

  /** The same for the event that makes the PDF of this order's delivery challan (#434). */
  public static String challanPdfEventOf(JdbcTemplate database, OrderId order) {
    return eventOf(database, "invoice.make_challan_pdf", order);
  }

  private static String eventOf(JdbcTemplate database, String listener, OrderId order) {
    return database.queryForObject(
        "SELECT max(status) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        String.class,
        listener,
        "%" + order.value() + "%");
  }

  public static IssueInvoice asked(JdbcTemplate database, OrderId id) {
    Map<String, Object> order = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", id.value());
    var lines = new ArrayList<IssueInvoice.Line>();
    for (Map<String, Object> item :
        database.queryForList("SELECT * FROM orders.order_items WHERE order_id = ? ORDER BY position", id.value())) {
      lines.add(
          new IssueInvoice.Line(
              Kind.GOODS,
              new IssueInvoice.Product(
                  (String) item.get("name"),
                  (String) item.get("brand"),
                  (String) item.get("choices"),
                  (String) item.get("hsn_code")),
              (int) item.get("gst_rate_bps"),
              money(item, "unit_price_paise"),
              (int) item.get("quantity"),
              money(item, "amount_paise"),
              money(item, "discount_paise"),
              money(item, "taxable_paise"),
              money(item, "cgst_paise"),
              money(item, "sgst_paise"),
              money(item, "igst_paise")));
    }
    int rate = lines.getFirst().gstRateBps();
    lines.addAll(fee(Kind.DELIVERY_FEE, rate, order, "delivery"));
    lines.addAll(fee(Kind.CASH_FEE, rate, order, "cash_fee"));
    return new IssueInvoice(
        id,
        (String) order.get("number"),
        ((Timestamp) order.get("placed_at")).toInstant(),
        IssueInvoice.Payment.valueOf((String) order.get("payment_method")),
        new IssueInvoice.Buyer(
            (String) order.get("deliver_to"),
            (String) order.get("line1"),
            (String) order.get("line2"),
            (String) order.get("city"),
            IndianState.valueOf((String) order.get("state")),
            (String) order.get("pincode")),
        IndianState.valueOf((String) order.get("shop_state")),
        IndianState.valueOf((String) order.get("place_of_supply")),
        lines,
        money(order, "discount_paise"),
        money(order, "total_paise"),
        money(order, "taxable_paise"),
        money(order, "cgst_paise"),
        money(order, "sgst_paise"),
        money(order, "igst_paise"));
  }

  /** Nothing for an order without this fee. */
  private static List<IssueInvoice.Line> fee(Kind kind, int rate, Map<String, Object> order, String columns) {
    Money amount = money(order, kind == Kind.DELIVERY_FEE ? "delivery_fee_paise" : "cash_fee_paise");
    if (amount.equals(Money.ZERO)) {
      return List.of();
    }
    return List.of(
        new IssueInvoice.Line(
            kind,
            null,
            rate,
            amount,
            1,
            amount,
            Money.ZERO,
            money(order, columns + "_taxable_paise"),
            money(order, columns + "_cgst_paise"),
            money(order, columns + "_sgst_paise"),
            money(order, columns + "_igst_paise")));
  }

  private static Money money(Map<String, Object> row, String column) {
    return new Money((long) row.get(column));
  }
}
