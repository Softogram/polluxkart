package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.SendingBack.assertSentBack;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.invoice.Gstr1Zip;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The export for the accountant (#158) over orders that shoppers placed at the checkout, and that an admin shipped and
 * recorded as come back, all by the shop's own addresses. This month holds the invoices of every other test too, so
 * each test looks for the rows of its own orders. The ids are those of docs/design/test/issue-158-gstr1-export.md.
 */
@IntegrationTest
class Gstr1OfRealOrdersTest {

  private static final List<String> AMOUNTS =
      List.of("Value", "Taxable Value", "Integrated Tax Amount", "Central Tax Amount", "State/UT Tax Amount");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private SendingBack sendingBack;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    sendingBack = new SendingBack(shop, people, port);
    shopper = sendingBack.cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    sendingBack.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** O1: the invoice has the order's own amounts, and the credit note takes exactly those away again. */
  @Test
  void aShippedOrderCountsAndOneThatCameBackIsTakenOff() {
    Placed kept = sendingBack.shippedInCash(shopper);
    Placed cameBack = sendingBack.shippedWithTwoLines(shopper).order();
    assertSentBack(sendingBack.allBack(cameBack, UUID.randomUUID()), cameBack);
    // The credit note is issued after the move.
    assertThat(sendingBack.factsOf(cameBack).creditNotes()).containsExactly("SENT_BACK");

    assertThat(rowsOf("invoices", kept)).isEqualTo(amountsOf(kept, 1));
    assertThat(rowsOf("invoices", cameBack)).isEqualTo(amountsOf(cameBack, 1));
    assertThat(rowsOf("credit_notes", cameBack)).isEqualTo(amountsOf(cameBack, -1));
  }

  /**
   * O2: whatever else was issued this month, the tables add up to it, and each number stands in exactly one run: the
   * invoices and credit notes in the list of every document, and the delivery challans in the summary.
   */
  @Test
  void thisWholeMonthAddsUp() {
    Placed order = sendingBack.shippedInCash(shopper);

    Gstr1Zip zip = monthOf(document("invoices", order));

    List<String> folders =
        zip.files().keySet().stream()
            .filter(name -> name.endsWith("summary.csv"))
            .map(name -> name.substring(0, name.length() - "summary.csv".length()))
            .toList();
    assertThat(folders).isNotEmpty();
    for (String folder : folders) {
      List<String> net = summary(zip, folder, "Invoices minus credit notes");
      List<String> tables = summary(zip, folder, "Tables 5 and 7 and 9B together");
      List<String> late = summary(zip, folder, "Late credit notes - in no table");
      for (int i = 0; i < AMOUNTS.size(); i++) {
        assertThat(Gstr1Zip.paise(tables.get(i)) + Gstr1Zip.paise(late.get(i)))
            .as(folder + AMOUNTS.get(i))
            .isEqualTo(Gstr1Zip.paise(net.get(i)))
            .isEqualTo(zip.sum(folder + "documents.csv", AMOUNTS.get(i)));
      }
      // Table 13 also counts the delivery challans of the month (#434), which other tests issue too, and which only
      // the summary counts besides it.
      Map<Boolean, Long> counted =
          zip.rowsOf(folder + "docs.csv").stream()
              .collect(
                  Collectors.partitioningBy(
                      row -> row.get("Nature of Document").startsWith("Delivery Challan"),
                      Collectors.summingLong(row -> Long.parseLong(row.get("Total Number")))));
      assertThat(counted.get(false))
          .as(folder + "invoices and credit notes")
          .isEqualTo(zip.column(folder + "documents.csv", "Number").stream().distinct().count())
          .isPositive();
      assertThat(counted.get(true))
          .as(folder + "delivery challans")
          .isEqualTo(Long.parseLong(summaryRow(zip, folder, "Delivery challans - only in table 13").get("Documents")));
    }
  }

  private static List<String> summary(Gstr1Zip zip, String folder, String what) {
    Map<String, String> row = summaryRow(zip, folder, what);
    return AMOUNTS.stream().map(row::get).toList();
  }

  private static Map<String, String> summaryRow(Gstr1Zip zip, String folder, String what) {
    return zip.rowsOf(folder + "summary.csv").stream()
        .filter(one -> one.get("Sum").equals(what))
        .findFirst()
        .orElseThrow();
  }

  /** What the export says of the order's invoice or credit note, all its rates together, in paise. */
  private List<Long> rowsOf(String table, Placed order) {
    Map<String, Object> document = document(table, order);
    Gstr1Zip zip = monthOf(document);
    List<Map<String, String>> rows =
        zip.files().keySet().stream()
            .filter(name -> name.endsWith("documents.csv"))
            .flatMap(name -> zip.rowsOf(name).stream())
            .filter(row -> row.get("Number").equals(document.get("number")))
            .toList();
    assertThat(rows).as("rows of " + document.get("number")).isNotEmpty();
    return AMOUNTS.stream()
        .map(amount -> rows.stream().mapToLong(row -> Gstr1Zip.paise(row.get(amount))).sum())
        .toList();
  }

  private Map<String, Object> document(String table, Placed order) {
    String sql =
        table.equals("invoices")
            ? "SELECT number, issued_at FROM invoice.invoices WHERE order_id = ?"
            : """
              SELECT note.number, note.issued_at
                FROM invoice.credit_notes note JOIN invoice.invoices i ON i.id = note.invoice_id WHERE i.order_id = ?
              """;
    return database.queryForMap(sql, order.id().value());
  }

  /** The export of the month in which it was issued. A test that runs over midnight has two of them. */
  private Gstr1Zip monthOf(Map<String, Object> document) {
    var day = ((Timestamp) document.get("issued_at")).toInstant().atZone(ZoneId.of("Asia/Kolkata"));
    return Gstr1Zip.of(sendingBack.admin, YearMonth.from(day).toString(), "MONTH");
  }

  /** What the order itself stores, or the opposite of it. */
  private List<Long> amountsOf(Placed order, int sign) {
    Map<String, Object> row =
        database.queryForMap(
            "SELECT total_paise, taxable_paise, igst_paise, cgst_paise, sgst_paise FROM orders.orders WHERE id = ?",
            order.id().value());
    assertThat((long) row.get("total_paise")).isPositive();
    return row.values().stream().map(amount -> sign * (long) amount).toList();
  }
}
