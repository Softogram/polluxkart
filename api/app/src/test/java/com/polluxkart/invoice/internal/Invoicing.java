package com.polluxkart.invoice.internal;

import com.polluxkart.Photo;
import com.polluxkart.invoice.OrderToInvoice;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.persistence.ChallanBook;
import com.polluxkart.invoice.internal.persistence.CreditNoteBook;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issues invoices, credit notes and delivery challans as the shop does, by a clock of the test's own. The numbers of a
 * year belong to the whole shared test database, and nothing ever takes a paper back. So each test takes financial years
 * that no other test has, for each series apart.
 * Every shop, person and GSTIN is made up.
 */
final class Invoicing {

  /**
   * Far from the year in which the tests run, and before 2100, where the two digits of a year begin again. Each series
   * has these years to itself, so a test takes one only when it needs one, never in a {@code @BeforeEach} of tests that
   * do not.
   */
  private static final int FIRST_OWN_YEAR = 2030;

  private static final int LAST_YEAR = 2099;

  private static final AtomicInteger NEXT_YEAR = new AtomicInteger(FIRST_OWN_YEAR);

  /** The numbers of credit notes are a series of their own, so their years are counted apart. */
  private static final AtomicInteger NEXT_YEAR_OF_CREDIT_NOTES = new AtomicInteger(FIRST_OWN_YEAR);

  /** The numbers of delivery challans are a series of their own too (#434). */
  private static final AtomicInteger NEXT_YEAR_OF_CHALLANS = new AtomicInteger(FIRST_OWN_YEAR);

  /** The invoices that a test takes back were issued in this year, which all such tests share. */
  static final FinancialYear LONG_AGO = new FinancialYear(2005);

  /**
   * Years in which no series has a number, for tests that read everything of a month (#158), from 2000 to 2024. Not
   * {@link #LONG_AGO}, and not 2001, in which {@link #complete} changes the settings: a change of the prefix is refused
   * in a year that has invoices.
   */
  private static final List<Integer> YEARS_OF_BOTH =
      IntStream.rangeClosed(2000, 2024).filter(year -> year != LONG_AGO.begins() && year != 2001).boxed().toList();

  private static int nextOfBoth = 0;

  static final IndianState UP = IndianState.UTTAR_PRADESH;
  static final IndianState KARNATAKA = IndianState.KARNATAKA;

  private final ApplicationContext shop;
  private final JdbcTemplate database;

  Invoicing(ApplicationContext shop, JdbcTemplate database) {
    this.shop = shop;
    this.database = database;
  }

  static FinancialYear ownYear() {
    return taken(NEXT_YEAR.getAndIncrement(), "invoices");
  }

  /** A year without a credit note. Tests of invoices issue in it too, so look only at its credit notes. */
  static FinancialYear ownYearOfCreditNotes() {
    return taken(NEXT_YEAR_OF_CREDIT_NOTES.getAndIncrement(), "credit notes");
  }

  /** A year without a delivery challan. Tests of invoices issue in it too, so look only at its challans. */
  static FinancialYear ownYearOfChallans() {
    return taken(NEXT_YEAR_OF_CHALLANS.getAndIncrement(), "delivery challans");
  }

  /** Two years without a delivery challan, one after the other. */
  static FinancialYear[] twoYearsOfChallans() {
    int first = NEXT_YEAR_OF_CHALLANS.getAndAdd(2);
    return new FinancialYear[] {taken(first, "delivery challans"), taken(first + 1, "delivery challans")};
  }

  /** A year without an invoice, without a credit note and without a challan. */
  static synchronized FinancialYear ownYearOfBoth() {
    if (nextOfBoth >= YEARS_OF_BOTH.size()) {
      throw new IllegalStateException(
          "no empty year is left: take one only in a test that reads everything of a month, or free more years");
    }
    return new FinancialYear(YEARS_OF_BOTH.get(nextOfBoth++));
  }

  /** Two years one after the other without an invoice, a credit note or a challan. */
  static synchronized FinancialYear[] twoYearsOfBoth() {
    FinancialYear first = ownYearOfBoth();
    FinancialYear second = ownYearOfBoth();
    while (second.begins() != first.begins() + 1) {
      first = second;
      second = ownYearOfBoth();
    }
    return new FinancialYear[] {first, second};
  }

  private static FinancialYear taken(int year, String series) {
    if (year > LAST_YEAR) {
      throw new IllegalStateException(
          "no year of " + series + " is left: take one only in a test that needs it, or free more years");
    }
    return new FinancialYear(year);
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
        creditNotesBy(clock),
        challansBy(clock),
        shop,
        clock,
        shop.getBean(PlatformTransactionManager.class));
  }

  Challans challansAt(Instant moment) {
    return challansBy(Clock.fixed(moment, ZoneOffset.UTC));
  }

  Challans challansBy(Clock clock) {
    return new Challans(
        shop.getBean(StoreSettings.class),
        shop.getBean(InvoiceBook.class),
        shop.getBean(CreditNoteBook.class),
        shop.getBean(ChallanBook.class),
        shop,
        clock,
        shop.getBean(PlatformTransactionManager.class));
  }

  CreditNotes creditNotesAt(Instant moment) {
    return creditNotesBy(Clock.fixed(moment, ZoneOffset.UTC));
  }

  private CreditNotes creditNotesBy(Clock clock) {
    return new CreditNotes(
        shop.getBean(StoreSettings.class),
        shop.getBean(InvoiceBook.class),
        shop.getBean(CreditNoteBook.class),
        shop,
        clock,
        shop.getBean(PlatformTransactionManager.class));
  }

  /** An order over a phone that got its invoice long ago. */
  OrderId invoiced() {
    return at(dayOf(LONG_AGO, 1)).issue(phone()).order();
  }

  /** The settings of the shop, as an admin changes them at that moment. */
  TaxSettingsAdmin settingsAt(Instant moment) {
    return new TaxSettingsAdmin(
        shop.getBean(StoreSettings.class),
        shop.getBean(InvoiceBook.class),
        shop.getBean(InvoiceLog.class),
        shop,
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

  /** The numbers of the credit notes of a year, in their order. */
  List<String> creditNotesOf(FinancialYear year) {
    return database.queryForList(
        "SELECT number FROM invoice.credit_notes WHERE financial_year = ? ORDER BY sequence_number",
        String.class,
        year.begins());
  }

  /** The numbers of the delivery challans of a year, in their order. */
  List<String> challansOf(FinancialYear year) {
    return database.queryForList(
        "SELECT number FROM invoice.challans WHERE financial_year = ? ORDER BY sequence_number",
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

  /** How many credit notes the shop counted for the year, or null when it has none. */
  Long lastCreditNoteCounted(FinancialYear year) {
    return database.queryForObject(
        "SELECT max(last_number) FROM invoice.credit_note_sequences WHERE financial_year = ?",
        Long.class,
        year.begins());
  }

  /** How many challans the shop counted for the year, or null when it has none. */
  Long lastChallanCounted(FinancialYear year) {
    return database.queryForObject(
        "SELECT max(last_number) FROM invoice.challan_sequences WHERE financial_year = ?", Long.class, year.begins());
  }

  /** How often a listener is told of an order. The rows are written in the transaction that tells it. */
  int timesTold(String listener, OrderId order) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        Integer.class,
        listener,
        "%" + order.value() + "%");
  }

  /**
   * Saves a copy of a row, as the running shop could.
   *
   * @param key the column that finds the one row, and whose value in the copy comes back
   * @param changes other values for some columns, written as SQL
   */
  String copyRow(String table, String key, UUID value, Map<String, String> changes) {
    List<String> columns =
        database.queryForList(
            """
            SELECT column_name FROM information_schema.columns
             WHERE table_schema = 'invoice' AND table_name = ? ORDER BY ordinal_position
            """,
            String.class,
            table);
    String values =
        columns.stream().map(column -> changes.getOrDefault(column, column)).collect(Collectors.joining(", "));
    return database.queryForObject(
        "INSERT INTO invoice.%s (%s) SELECT %s FROM invoice.%s WHERE %s = ? RETURNING %s"
            .formatted(table, String.join(", ", columns), values, table, key, key),
        String.class,
        value);
  }

  /**
   * Checks at once what waits for the end of a transaction, and then takes everything back.
   *
   * @return the refusal of the database, or an empty text
   */
  String refusal(Runnable work) {
    return new TransactionTemplate(shop.getBean(PlatformTransactionManager.class))
        .execute(
            status -> {
              status.setRollbackOnly();
              try {
                work.run();
                database.execute("SET CONSTRAINTS ALL IMMEDIATE");
                return "";
              } catch (DataAccessException refused) {
                return String.valueOf(refused.getMostSpecificCause().getMessage());
              }
            });
  }

  UUID invoiceOf(OrderId order) {
    return database.queryForObject("SELECT id FROM invoice.invoices WHERE order_id = ?", UUID.class, order.value());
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
    return OrderToInvoice.pdfEventOf(database, order);
  }

  /** The same for the PDF of this order's credit note (#388). */
  String creditNotePdfEventOf(OrderId order) {
    return OrderToInvoice.creditNotePdfEventOf(database, order);
  }

  /** The same for the PDF of this order's delivery challan (#434). */
  String challanPdfEventOf(OrderId order) {
    return OrderToInvoice.challanPdfEventOf(database, order);
  }

  /** The challan of an order with its lines and its picture, every column of it, as one text. */
  String everythingOfChallan(OrderId order) {
    return database.queryForObject(
        """
        SELECT to_jsonb(c)::text || to_jsonb(s)::text
               || (SELECT jsonb_agg(l ORDER BY l.position)::text FROM invoice.challan_lines l WHERE l.challan_id = c.id)
          FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id
          JOIN invoice.signatures s ON s.sha256 = c.signature_sha256
         WHERE i.order_id = ?
        """,
        String.class,
        order.value());
  }

  UUID challanOf(OrderId order) {
    return database.queryForObject(
        "SELECT c.id FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id WHERE i.order_id = ?",
        UUID.class,
        order.value());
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
