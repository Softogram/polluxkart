package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.KARNATAKA;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.Invoicing.phoneLine;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static com.polluxkart.invoice.internal.SeenInvoices.SEEN;
import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.addressForm;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoiceIssued;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * One invoice for an order, with everything copied as it was at that moment, and nothing that changes it (#155). The
 * ids are those of the test plan, docs/design/test/issue-155-issue-invoices-gapless-numbering.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class InvoicesTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Invoicing invoicing;

  @BeforeEach
  void aShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
  }

  @AfterEach
  void asANewShopHasThem() {
    FAILING.clear();
    invoicing.asANewShopHasThem();
  }

  /** I1: every column of the invoice and of its lines, read back from the tables. */
  @Test
  void anInvoiceHoldsTheSellerTheBuyerAndEachLine() {
    FinancialYear year = ownYear();
    Instant noon = dayOf(year, 40);
    IssueInvoice asked =
        asked(
            UP,
            UP,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 17_923_73, 17_923_73, 0),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 23_79, 23_78, 0),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 3_66, 3_66, 0),
            fee(Kind.DELIVERY_FEE, 500, 1_00, 95, 3, 2, 0));

    IssuedInvoice issued = invoicing.at(noon).issue(asked);

    String number = "PK/" + year.inShort() + "/000001";
    assertThat(issued).isEqualTo(new IssuedInvoice(asked.order(), number, noon, asked.buyer(), asked.total()));
    Map<String, Object> row = rowOf(asked.order());
    String signature = database.queryForObject("SELECT sha256 FROM invoice.store_signature", String.class);
    assertThat(row)
        .hasSize(28)
        .containsKey("id")
        .containsEntry("order_id", asked.order().value())
        .containsEntry("order_number", "PK2612-00042")
        .containsEntry("number", number)
        .containsEntry("financial_year", year.begins())
        .containsEntry("sequence_number", 1L)
        .containsEntry("issued_at", Timestamp.from(noon))
        .containsEntry("seller_legal_name", "Example Traders")
        .containsEntry("seller_gstin", TaxSettingsPage.GSTIN_OF_UP)
        .containsEntry("seller_address_line1", "1 Example Road")
        .containsEntry("seller_address_line2", "Example Market")
        .containsEntry("seller_city", "Lucknow")
        .containsEntry("seller_state", "UTTAR_PRADESH")
        .containsEntry("seller_pincode", "226001")
        .containsEntry("signature_sha256", signature)
        .containsEntry("buyer_name", "Priya Sharma")
        .containsEntry("buyer_address_line1", "Flat 4B, Lotus Apartments")
        .containsEntry("buyer_address_line2", "Baner Road")
        .containsEntry("buyer_city", "Somewhere")
        .containsEntry("buyer_state", "UTTAR_PRADESH")
        .containsEntry("buyer_pincode", "411045")
        .containsEntry("place_of_supply", "UTTAR_PRADESH")
        .containsEntry("discount_paise", 1_000_00L)
        .containsEntry("total_paise", 2_36_048_00L)
        .containsEntry("taxable_paise", 2_00_145_60L)
        .containsEntry("cgst_paise", 17_951_21L)
        .containsEntry("sgst_paise", 17_951_19L)
        .containsEntry("igst_paise", 0L);
    assertThat(linesOf(asked.order()))
        .containsExactly(
            "1 GOODS Galaxy S26|Samsung|Black|85171300 at 1800: 11800000 x 2 = 23600000 - 100000, 19915254 + 1792373 + 1792373 + 0",
            "2 GOODS USB-C cable|Samsung|Black|85171300 at 500: 99900 x 1 = 99900 - 0, 95143 + 2379 + 2378 + 0",
            "3 DELIVERY_FEE  at 1800: 4800 x 1 = 4800 - 0, 4068 + 366 + 366 + 0",
            "4 DELIVERY_FEE  at 500: 100 x 1 = 100 - 0, 95 + 3 + 2 + 0");
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM invoice.signatures kept JOIN invoice.store_signature now USING (picture, sha256)",
                Long.class))
        .as("the picture itself is kept")
        .isEqualTo(1);
  }

  /** I2: the worked examples of data-model.md. The amounts were worked out by hand there, not by the shop. */
  @ParameterizedTest(name = "{0}")
  @MethodSource("workedExamples")
  void theWorkedExamplesComeOutToThePaisa(String name, IssueInvoice asked, List<Long> amounts) {
    invoicing.at(dayOf(ownYear(), 5)).issue(asked);

    Map<String, Object> row = rowOf(asked.order());
    assertThat(
            Stream.of("discount_paise", "total_paise", "taxable_paise", "cgst_paise", "sgst_paise", "igst_paise")
                .map(row::get))
        .containsExactlyElementsOf(amounts);
  }

  static Stream<Arguments> workedExamples() {
    return Stream.of(
        Arguments.of(
            "a phone in the shop's state",
            asked(UP, UP, phoneLine(UP, UP)),
            List.of(0L, 1_18_000_00L, 1_00_000_00L, 9_000_00L, 9_000_00L, 0L)),
        Arguments.of(
            "the phone to another state",
            asked(UP, KARNATAKA, phoneLine(UP, KARNATAKA)),
            List.of(0L, 1_18_000_00L, 1_00_000_00L, 0L, 0L, 18_000_00L)),
        Arguments.of(
            "a cable whose tax has an odd paisa",
            asked(UP, UP, goods("USB-C cable", 1800, 999_00, 1, 0, 846_61, 76_20, 76_19, 0)),
            List.of(0L, 999_00L, 846_61L, 76_20L, 76_19L, 0L)),
        Arguments.of(
            "the cable with Rs 100 off",
            asked(UP, UP, goods("USB-C cable", 1800, 999_00, 1, 100_00, 761_86, 68_57, 68_57, 0)),
            List.of(100_00L, 899_00L, 761_86L, 68_57L, 68_57L, 0L)));
  }

  /** I3: a repeat gets the same invoice, whatever changed since, and also while nothing new could be issued. */
  @Test
  void aRepeatGetsTheInvoiceOfTheOrderAgain() {
    FinancialYear year = ownYear();
    IssueInvoice asked = phone();
    IssuedInvoice first = invoicing.at(dayOf(year, 1)).issue(asked);

    assertThat(invoicing.at(dayOf(year, 90)).issue(asked)).as("three months later").isEqualTo(first);
    invoicing.complete(inBengaluru("PK"));
    assertThat(invoicing.at(dayOf(year, 90)).issue(asked)).as("the shop has moved").isEqualTo(first);
    invoicing.asANewShopHasThem();
    assertThat(invoicing.at(dayOf(ownYear(), 1)).issue(asked)).as("without any settings").isEqualTo(first);

    assertThat(invoicing.numbersOf(year)).containsExactly(first.number());
    assertThat(invoice.invoicesOf(List.of(asked.order()))).containsExactly(first);
  }

  /** I4: nothing is issued while the shop's settings lack something, or say another state than the order. */
  @Test
  void nothingIsIssuedWithoutTheWholeSettings() {
    FinancialYear year = ownYear();
    Invoices invoices = invoicing.at(dayOf(year, 1));
    IssueInvoice asked = phone();

    database.update("UPDATE invoice.store_signature SET picture = NULL, sha256 = NULL");
    refuses(invoices, asked, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);
    invoicing.asANewShopHasThem();
    refuses(invoices, asked, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);
    invoicing.complete(inBengaluru("PK"));
    refuses(invoices, asked, InvoiceErrorCode.INVOICE_STATE_CHANGED);

    assertThat(invoicing.numbersOf(year)).isEmpty();
    assertThat(invoicing.lastCounted(year)).isNull();
    assertThat(invoices.invoicesOf(List.of(asked.order()))).isEmpty();
    invoicing.complete(inLucknow("PK"));
    assertThat(invoices.issue(asked).number()).isEqualTo("PK/" + year.inShort() + "/000001");
  }

  /**
   * H6 of #149: shipping asks before it begins whether the invoice could be issued, and nothing is issued by asking.
   * Once an order has its invoice, the answer is yes whatever the settings say now, because the invoice stays.
   */
  @Test
  void whetherAnInvoiceCouldBeIssuedIsAskedWithoutIssuingIt() {
    FinancialYear year = ownYear();
    Invoices invoices = invoicing.at(dayOf(year, 20));
    IssueInvoice asked = phone();

    invoices.requireIssuable(asked.order(), UP);
    assertThatThrownBy(() -> invoices.requireIssuable(asked.order(), KARNATAKA))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_STATE_CHANGED));
    invoicing.asANewShopHasThem();
    assertThatThrownBy(() -> invoices.requireIssuable(asked.order(), UP))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE));
    assertThat(invoicing.numbersOf(year)).as("asking issues nothing").isEmpty();
    assertThat(invoicing.lastCounted(year)).isNull();

    invoicing.complete(inLucknow("PK"));
    IssuedInvoice issued = invoices.issue(asked);
    invoicing.asANewShopHasThem();
    invoices.requireIssuable(asked.order(), UP);
    invoices.requireIssuable(asked.order(), KARNATAKA);
    assertThat(invoicing.numbersOf(year)).containsExactly(issued.number());
  }

  /**
   * H7 of #149: the daily check reads every invoice page by page, from the first or from a number, across financial
   * years, each once and in the order of their numbers.
   */
  @Test
  void invoicesAreReadPageByPageInTheOrderOfTheirNumbers() {
    FinancialYear first = ownYear();
    FinancialYear second = ownYear();
    var ours = new ArrayList<String>();
    for (FinancialYear year : List.of(second, first)) {
      Invoices invoices = invoicing.at(dayOf(year, 30));
      for (int i = 0; i < 3; i++) {
        ours.add(invoices.issue(phone()).number());
      }
    }
    List<String> all =
        database.queryForList(
            "SELECT number FROM invoice.invoices ORDER BY financial_year, sequence_number", String.class);

    var read = new ArrayList<String>();
    String after = null;
    for (List<IssuedInvoice> page = invoice.invoicesAfter(null, 2);
        !page.isEmpty();
        page = invoice.invoicesAfter(after, 2)) {
      assertThat(page).hasSizeLessThanOrEqualTo(2);
      assertThat(page).extracting(IssuedInvoice::number).as("only after %s", after).doesNotContain(after);
      page.forEach(one -> read.add(one.number()));
      after = page.getLast().number();
    }

    assertThat(read.subList(0, all.size())).isEqualTo(all);
    assertThat(read).doesNotHaveDuplicates();
    assertThat(all.indexOf(ours.get(3))).as("an older year comes first").isLessThan(all.indexOf(ours.get(0)));
    String middle = ours.get(4);
    assertThat(invoice.invoicesAfter(middle, 1)).extracting(IssuedInvoice::number).containsExactly(ours.get(5));
    for (int most : new int[] {0, 501}) {
      assertThatThrownBy(() -> invoice.invoicesAfter(null, most)).isInstanceOf(IllegalArgumentException.class);
    }
  }

  private static void refuses(Invoices invoices, IssueInvoice asked, InvoiceErrorCode code) {
    assertThatThrownBy(() -> invoices.issue(asked))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code));
  }

  /** I5: one event for each invoice, none for a repeat, and none for an invoice that was never saved. */
  @Test
  void eachInvoiceIsToldOfOnce() {
    Invoices invoices = invoicing.at(dayOf(ownYear(), 1));
    IssueInvoice failing = phone();
    FAILING.add(failing.order());
    assertThatThrownBy(() -> invoices.issue(failing)).hasMessage("the power went out");
    IssueInvoice asked = phone();

    IssuedInvoice issued = invoices.issue(asked);
    invoices.issue(asked);
    IssuedInvoice next = invoices.issue(phone());

    // The event of the next one shows that those before it had their time.
    await().until(() -> heardOf(next.order()).size() == 1);
    assertThat(heardOf(asked.order()))
        .containsExactly(new InvoiceIssued(asked.order(), issued.number(), issued.issuedAt()));
    assertThat(heardOf(failing.order())).isEmpty();
  }

  private static List<InvoiceIssued> heardOf(OrderId order) {
    return SEEN.stream().filter(event -> event.order().equals(order)).toList();
  }

  /** I6: only the orders asked about, the oldest first, and none for an order that was not shipped. */
  @Test
  void theInvoicesOfOrdersAreThoseAskedAbout() {
    Invoices invoices = invoicing.at(dayOf(ownYear(), 1));
    IssuedInvoice first = invoices.issue(phone());
    invoices.issue(phone());
    IssuedInvoice third = invoices.issue(phone());
    var notShipped = new OrderId(UUID.randomUUID());

    assertThat(invoice.invoicesOf(List.of(third.order(), notShipped, first.order()))).containsExactly(first, third);
    assertThat(invoice.invoicesOf(List.of(notShipped))).isEmpty();
    assertThat(invoice.invoicesOf(List.of())).isEmpty();
  }

  /** I7: other services can issue, ask whether they could, read, and nothing else (#149). */
  @Test
  void noMethodOfTheInterfaceChangesOrDeletesAnInvoice() {
    assertThat(Arrays.stream(InvoiceApi.class.getMethods()).map(Method::getName))
        .containsExactlyInAnyOrder("taxDetails", "issue", "requireIssuable", "invoicesOf", "invoicesAfter");
  }

  /**
   * I8: an order placed over HTTP: its invoice has the amounts that the order stores, and keeps them, the seller, the
   * buyer and the product when all of them change afterwards.
   */
  @Test
  void theInvoiceOfARealOrderKeepsWhatTheOrderStored(CapturedOutput output) {
    Browser admin = people.admin(port).browser();
    Browser shopper = people.shopper(port).browser();
    String pincode = "440010";
    OrderId order;
    String product;
    String home;
    try {
      var store = new Store(admin, database);
      String sku = store.phone("Galaxy A56").getFirst();
      product = store.productOf(sku, database);
      store.receive(sku, 5);
      directory.importDirectory(Areas.file(pincode + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
      areas.add(
          new UserId(UUID.randomUUID()), Areas.inDays("Lucknow", Areas.states(UP), 2, 4, false), AreaPlace.FIRST);
      database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 4900");
      home = address(shopper, "UTTAR_PRADESH", pincode);
      add(shopper, sku, 3);
      long total = totalOf(shopper, home, "ONLINE");
      order =
          new OrderId(
              idOf(
                  database,
                  placed(place(shopper, UUID.randomUUID().toString(), home, "ONLINE", total))
                      .required("number")
                      .asString()));
    } finally {
      database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 0");
      Areas.asANewShopHasThem(database);
    }
    IssueInvoice asked = asOrderAsks(order);

    // Through the bean and the clock of the running shop, as the shipping will call it (#149).
    IssuedInvoice issued = invoice.issue(asked);

    assertThat(issued.number()).matches("PK/[0-9]{2}-[0-9]{2}/[0-9]{6}");
    assertThat(
            database.queryForMap(
                """
                SELECT total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise, discount_paise
                  FROM invoice.invoices WHERE order_id = ?
                """,
                order.value()))
        .isEqualTo(
            database.queryForMap(
                """
                SELECT total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise, discount_paise
                  FROM orders.orders WHERE id = ?
                """,
                order.value()))
        .containsEntry("total_paise", 3 * 29_999_00L + 49_00L);
    assertThat(
            database.queryForList(
                """
                SELECT position, name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity, amount_paise,
                       discount_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise
                  FROM invoice.invoice_lines
                 WHERE kind = 'GOODS' AND invoice_id = (SELECT id FROM invoice.invoices WHERE order_id = ?)
                """,
                order.value()))
        .hasSize(1)
        .isEqualTo(
            database.queryForList(
                """
                SELECT position, name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity, amount_paise,
                       discount_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise
                  FROM orders.order_items WHERE order_id = ?
                """,
                order.value()));

    String before = invoicing.everythingOf(order);
    TaxSettingsPage.moveToKarnataka(admin);
    invoicing.complete(inBengaluru("PK"));
    assertThat(shopper.put("/api/v1/me/addresses/" + home, addressForm("UTTAR_PRADESH", pincode, "9 New Street")).status())
        .isBetween(200, 204);
    assertThat(database.update("UPDATE catalog.products SET name = 'Another name' WHERE id = ?::uuid", product))
        .isEqualTo(1);
    assertThat(invoicing.everythingOf(order))
        .isEqualTo(before)
        .contains("Lotus", "Example Traders", "Galaxy A56")
        .doesNotContain("New Street", "Another name", "Bengaluru");
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments", "9 New Street");
  }

  /** What the shipping will do with an order whose goods have one GST rate (#149). */
  private IssueInvoice asOrderAsks(OrderId id) {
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
    lines.add(
        fee(
            Kind.DELIVERY_FEE,
            lines.getFirst().gstRateBps(),
            (long) order.get("delivery_fee_paise"),
            (long) order.get("delivery_taxable_paise"),
            (long) order.get("delivery_cgst_paise"),
            (long) order.get("delivery_sgst_paise"),
            (long) order.get("delivery_igst_paise")));
    return new IssueInvoice(
        id,
        (String) order.get("number"),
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

  private static Money money(Map<String, Object> row, String column) {
    return new Money((long) row.get(column));
  }

  private Map<String, Object> rowOf(OrderId order) {
    return database.queryForMap("SELECT * FROM invoice.invoices WHERE order_id = ?", order.value());
  }

  private List<String> linesOf(OrderId order) {
    return database.queryForList(
        """
        SELECT position || ' ' || kind || ' ' || concat_ws('|', name, brand, choices, hsn_code) || ' at '
               || gst_rate_bps || ': ' || unit_price_paise || ' x ' || quantity || ' = ' || amount_paise || ' - '
               || line.discount_paise || ', ' || line.taxable_paise || ' + ' || line.cgst_paise || ' + '
               || line.sgst_paise || ' + ' || line.igst_paise
          FROM invoice.invoice_lines line JOIN invoice.invoices i ON i.id = line.invoice_id
         WHERE i.order_id = ? ORDER BY position
        """,
        String.class,
        order.value());
  }
}
