package com.polluxkart.invoice.internal;

import com.polluxkart.Photo;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.invoice.internal.persistence.StoreSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Issues invoices as the shop does, by a clock of the test's own. The numbers of a year belong to the whole shared
 * test database, and nothing ever takes an invoice back. So each test takes financial years that no other test has.
 * Every shop, person and GSTIN is made up.
 */
final class Invoicing {

  /** Far from the year in which the tests run, and before 2100, where the two digits of a year begin again. */
  private static final AtomicInteger NEXT_YEAR = new AtomicInteger(2030);

  static final IndianState UP = IndianState.UTTAR_PRADESH;
  static final IndianState KARNATAKA = IndianState.KARNATAKA;

  private final ApplicationContext shop;
  private final JdbcTemplate database;

  Invoicing(ApplicationContext shop, JdbcTemplate database) {
    this.shop = shop;
    this.database = database;
  }

  static FinancialYear ownYear() {
    return new FinancialYear(NEXT_YEAR.getAndIncrement());
  }

  /** Noon in India on a day of the financial year, counted from 0 for 1 April. */
  static Instant dayOf(FinancialYear year, int day) {
    return LocalDate.of(year.begins(), 4, 1).plusDays(day).atTime(12, 0).atZone(FinancialYear.INDIA).toInstant();
  }

  Invoices at(Instant moment) {
    return by(Clock.fixed(moment, ZoneOffset.UTC));
  }

  Invoices by(Clock clock) {
    return new Invoices(
        shop.getBean(StoreSettings.class),
        shop.getBean(InvoiceBook.class),
        shop.getBean(InvoicePdfs.class),
        shop,
        clock,
        shop.getBean(PlatformTransactionManager.class));
  }

  /** The settings of the shop, as an admin changes them at that moment. */
  TaxSettingsAdmin settingsAt(Instant moment) {
    return new TaxSettingsAdmin(
        shop.getBean(StoreSettings.class),
        shop.getBean(InvoiceBook.class),
        shop.getBean(InvoiceLog.class),
        Clock.fixed(moment, ZoneOffset.UTC),
        shop.getBean(PlatformTransactionManager.class));
  }

  /** The details of a shop in Lucknow, with a prefix. */
  static TaxSettings inLucknow(String prefix) {
    return TaxSettings.typed(
        UP,
        new TaxSettings.Details(
            "Example Traders", TaxSettingsPage.GSTIN_OF_UP, "1 Example Road", "Example Market", "Lucknow", "226001", prefix));
  }

  static TaxSettings inBengaluru(String prefix) {
    return TaxSettings.typed(
        KARNATAKA,
        new TaxSettings.Details(
            "Example Traders South", TaxSettingsPage.GSTIN_OF_KARNATAKA, "2 Sample Street", null, "Bengaluru", "560001", prefix));
  }

  /** Everything that an invoice needs of the shop, as a day in a year that no test issues in. */
  void complete(TaxSettings settings) {
    TaxSettingsAdmin admin = settingsAt(Instant.parse("2001-06-01T00:00:00Z"));
    var who = new UserId(UUID.randomUUID());
    admin.change(who, admin.read().typed().version(), settings);
    admin.changeSignature(who, admin.read().signature().version(), Photo.jpeg(400, 200));
  }

  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  /** A phone at Rs 1,18,000 with 18% inside, to somebody in the shop's state: the first example of data-model.md. */
  static IssueInvoice phone() {
    return asked(UP, UP, phoneLine(UP, UP));
  }

  static Line phoneLine(IndianState shop, IndianState place) {
    return shop == place
        ? goods("Galaxy S26", 1800, 1_18_000_00, 1, 0, 1_00_000_00, 9_000_00, 9_000_00, 0)
        : goods("Galaxy S26", 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00);
  }

  static Line goods(
      String name, int rate, long price, int quantity, long discount, long taxable, long cgst, long sgst, long igst) {
    return new Line(
        Kind.GOODS,
        new Product(name, "Samsung", "Black", "85171300"),
        rate,
        new Money(price),
        quantity,
        new Money(price * quantity),
        new Money(discount),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  static Line fee(Kind kind, int rate, long amount, long taxable, long cgst, long sgst, long igst) {
    return new Line(
        kind,
        null,
        rate,
        new Money(amount),
        1,
        new Money(amount),
        Money.ZERO,
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  /** What an order of these lines asks, with the sums that an order stores. */
  static IssueInvoice asked(IndianState shop, IndianState place, Line... lines) {
    return new IssueInvoice(
        new OrderId(UUID.randomUUID()),
        "PK2612-00042",
        Instant.parse("2026-12-24T10:30:00.123456Z"),
        IssueInvoice.Payment.ONLINE,
        new IssueInvoice.Buyer("Priya Sharma", "Flat 4B, Lotus Apartments", "Baner Road", "Somewhere", place, "411045"),
        shop,
        place,
        List.of(lines),
        sum(lines, Line::discount),
        sum(lines, line -> line.amount().minus(line.discount())),
        sum(lines, Line::taxable),
        sum(lines, Line::cgst),
        sum(lines, Line::sgst),
        sum(lines, Line::igst));
  }

  private static Money sum(Line[] lines, Function<Line, Money> part) {
    return Arrays.stream(lines).map(part).reduce(Money.ZERO, Money::plus);
  }

  /** The numbers of a year, in their order. */
  List<String> numbersOf(FinancialYear year) {
    return database.queryForList(
        "SELECT number FROM invoice.invoices WHERE financial_year = ? ORDER BY sequence_number",
        String.class,
        year.begins());
  }

  /** The numbers from 1 to the last one, as a year without a gap has them. */
  static List<String> numbers(String prefix, FinancialYear year, int last) {
    var numbers = new ArrayList<String>();
    for (int running = 1; running <= last; running++) {
      numbers.add("%s/%s/%06d".formatted(prefix, year.inShort(), running));
    }
    return numbers;
  }

  /** What the shop counted for the year, or null when it has no invoice. */
  Long lastCounted(FinancialYear year) {
    return database.queryForObject(
        "SELECT max(last_number) FROM invoice.invoice_sequences WHERE financial_year = ?", Long.class, year.begins());
  }

  /** The invoice of an order with its lines and its picture, every column of it, as one text. */
  String everythingOf(OrderId order) {
    return database.queryForObject(
        """
        SELECT to_jsonb(i)::text || to_jsonb(s)::text
               || (SELECT jsonb_agg(l ORDER BY l.position)::text FROM invoice.invoice_lines l WHERE l.invoice_id = i.id)
          FROM invoice.invoices i JOIN invoice.signatures s ON s.sha256 = i.signature_sha256
         WHERE i.order_id = ?
        """,
        String.class,
        order.value());
  }

  /** How far the event that makes the PDF of this order's invoice is, such as COMPLETED or FAILED (#156). */
  String pdfEventOf(OrderId order) {
    return database.queryForObject(
        """
        SELECT max(status) FROM platform.event_publication
         WHERE listener_id = 'invoice.make_pdf' AND serialized_event LIKE ?
        """,
        String.class,
        "%" + order.value() + "%");
  }

  /**
   * Starts all of them behind one gate, so that they meet.
   *
   * @return what each answered, or the exception that it ended with, in the order of the calls
   */
  static <T> List<Object> atOnce(List<Callable<T>> calls) throws InterruptedException {
    var gate = new CyclicBarrier(calls.size());
    var answers = new ArrayList<Object>();
    try (var threads = Executors.newFixedThreadPool(calls.size())) {
      var running =
          calls.stream()
              .map(
                  call ->
                      threads.submit(
                          () -> {
                            gate.await();
                            return call.call();
                          }))
              .toList();
      for (var answer : running) {
        try {
          answers.add(answer.get());
        } catch (ExecutionException failed) {
          answers.add(failed.getCause());
        }
      }
    }
    return answers;
  }
}
