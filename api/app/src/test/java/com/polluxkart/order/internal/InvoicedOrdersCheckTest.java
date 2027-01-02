package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.shared.UserId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The daily check that names every GST invoice whose order did not leave the shop (#149), run here by hand with a
 * clock of the test's choosing. The shared test database holds the invoices of other tests too, whose orders some
 * other tests never made, so each test looks for the lines of its own invoices. The ids are those of
 * docs/design/test/issue-149-pack-and-ship.md.
 */
@IntegrationTest
class InvoicedOrdersCheckTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Shipping shipping;
  private String courier;
  private ListAppender<ILoggingEvent> lines;
  private Logger log;

  @BeforeEach
  void anAdminACourierAndTheChecksLines() {
    shipping = new Shipping(shop, people, port);
    courier = shipping.courier();
    lines = new ListAppender<>();
    lines.start();
    log = (Logger) LoggerFactory.getLogger(InvoicesOfUnshippedOrders.class);
    log.addAppender(lines);
  }

  @AfterEach
  void asANewShopHasIt() {
    log.detachAppender(lines);
    shipping.tidyUp();
  }

  /**
   * D1, D2 and D5: an invoice whose shipping stopped before the move is named once it is an hour old, and not before;
   * once the same parcel finished the shipping, it is not named any more.
   */
  @Test
  void anInvoiceWhoseOrderStayedPackedIsNamedOnceItIsAnHourOld() {
    Placed order = shipping.packedInCash();
    ShipRequestRows.write(database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(courier), "AWB-D1");
    String invoice =
        shop.getBean(InvoiceApi.class)
            .issue(ShippingInvoice.of(order.id(), shop.getBean(ShipRequests.class).forInvoice(order.id()).orElseThrow()))
            .number();

    int now = check(Clock.systemUTC());
    List<Map<String, Object>> young = linesOf(invoice);
    int later = check(Clock.offset(Clock.systemUTC(), Duration.ofHours(2)));
    List<Map<String, Object>> named = linesOf(invoice);

    assertThat(young).as("younger than an hour").isEmpty();
    assertThat(named)
        .singleElement()
        .isEqualTo(Map.of("event", "invoice_without_shipped_order", "invoiceNumber", invoice, "orderNumber", order.number(), "orderStatus", "PACKED"));
    assertThat(lines.list).hasSize(now + later);
    assertThat(lines.list).allSatisfy(line -> assertThat(line.getLevel().toString()).isEqualTo("ERROR"));

    lines.list.clear();
    assertShipped(shipping.ship(order, courier, "AWB-D1", UUID.randomUUID()), order);
    check(Clock.offset(Clock.systemUTC(), Duration.ofHours(2)));
    assertThat(linesOf(invoice)).as("its order left the shop").isEmpty();
  }

  /** D3: the invoices of orders that left the shop are not named: shipped, and delivered. */
  @Test
  void invoicesOfOrdersThatLeftAreNotNamed() {
    Placed shipped = shipping.packedInCash();
    Placed delivered = shipping.packedInCash();
    String one = assertShipped(shipping.ship(shipped, courier, "AWB-D3a", UUID.randomUUID()), shipped)
        .required("invoiceNumber")
        .asString();
    String other =
        assertShipped(shipping.ship(delivered, courier, "AWB-D3b", UUID.randomUUID()), delivered)
            .required("invoiceNumber")
            .asString();
    shop.getBean(OrderStates.class)
        .move(
            Move.delivery(
                delivered.id(),
                OrderStatus.SHIPPED,
                OrderStatus.DELIVERED,
                Mover.admin(new UserId(shipping.admin.id())),
                Delivering.today(),
                UUID.randomUUID()));

    check(Clock.offset(Clock.systemUTC(), Duration.ofHours(2)));

    assertThat(linesOf(one)).isEmpty();
    assertThat(linesOf(other)).isEmpty();
  }

  /** D4: with more invoices than one page, every invoice is read, each once, in the order of its number. */
  @Test
  void everyInvoiceIsReadOnceAcrossPages() {
    for (int i = 0; i < 3; i++) {
      Placed order = shipping.packedInCash();
      assertShipped(shipping.ship(order, courier, "AWB-D4-" + i, UUID.randomUUID()), order);
    }
    List<String> before =
        database.queryForList(
            "SELECT number FROM invoice.invoices ORDER BY financial_year, sequence_number", String.class);
    List<String> read = new CopyOnWriteArrayList<>();
    InvoiceApi real = shop.getBean(InvoiceApi.class);
    InvoiceApi counted =
        (InvoiceApi)
            Proxy.newProxyInstance(
                InvoiceApi.class.getClassLoader(),
                new Class<?>[] {InvoiceApi.class},
                (proxy, called, arguments) -> {
                  Object answer;
                  try {
                    answer = called.invoke(real, arguments);
                  } catch (InvocationTargetException e) {
                    throw e.getCause();
                  }
                  if (called.getName().equals("invoicesAfter")) {
                    assertThat((int) arguments[1]).isEqualTo(2);
                    for (Object invoice : (List<?>) answer) {
                      read.add(((IssuedInvoice) invoice).number());
                    }
                  }
                  return answer;
                });

    new InvoicesOfUnshippedOrders(counted, shop.getBean(ShipRequests.class), Clock.systemUTC()).run(2);

    assertThat(before).hasSizeGreaterThan(2);
    assertThat(read).doesNotHaveDuplicates();
    assertThat(read.subList(0, before.size())).isEqualTo(before);
  }

  /** D6: a page that holds the invoice it was asked to begin after stops the check, whose pages would never end. */
  @Test
  void aPageThatRepeatsItsInvoiceStopsTheCheck() {
    Placed order = shipping.packedInCash();
    assertShipped(shipping.ship(order, courier, "AWB-D6", UUID.randomUUID()), order);
    InvoiceApi real = shop.getBean(InvoiceApi.class);
    InvoiceApi repeating =
        (InvoiceApi)
            Proxy.newProxyInstance(
                InvoiceApi.class.getClassLoader(),
                new Class<?>[] {InvoiceApi.class},
                (proxy, called, arguments) -> {
                  if (called.getName().equals("invoicesAfter")) {
                    // Always the first page, whatever it was asked to begin after.
                    return real.invoicesAfter(null, (int) arguments[1]);
                  }
                  try {
                    return called.invoke(real, arguments);
                  } catch (InvocationTargetException e) {
                    throw e.getCause();
                  }
                });
    var check = new InvoicesOfUnshippedOrders(repeating, shop.getBean(ShipRequests.class), Clock.systemUTC());

    assertThatThrownBy(() -> check.run(2))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("began with it again");
  }

  /** Runs the check with this clock, and answers with how many it named. */
  private int check(Clock clock) {
    return new InvoicesOfUnshippedOrders(shop.getBean(InvoiceApi.class), shop.getBean(ShipRequests.class), clock)
        .run();
  }

  /** The lines of the check that name this invoice, each as its keys and values. */
  private List<Map<String, Object>> linesOf(String invoice) {
    List<Map<String, Object>> found = new ArrayList<>();
    for (ILoggingEvent line : lines.list) {
      Map<String, Object> said = new HashMap<>();
      line.getKeyValuePairs().forEach(pair -> said.put(pair.key, pair.value));
      if (invoice.equals(said.get("invoiceNumber"))) {
        found.add(said);
      }
    }
    return found;
  }
}
