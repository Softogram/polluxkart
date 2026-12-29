package com.polluxkart.order;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.OrderStates;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every change of an order's status passes {@link OrderStates#move}, which checks the table, the race and the key, and
 * writes the history, the event and the audit entry with it. Code that changed a status any other way would leave a
 * move without them. The database refuses it too (OrderMoveRulesTest). The ids are those of the test plan.
 */
class OneWayToMoveAnOrderTest {

  private static final JavaClasses SHOP =
      new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests()).importPackages("com.polluxkart");

  /** The folder api/, as the tests of app run in api/app. */
  private static final Path API = Path.of("").toAbsolutePath().getParent();

  private static final Pattern CHANGES_AN_ORDER =
      Pattern.compile("\\b(UPDATE|DELETE\\s+FROM|MERGE\\s+INTO)\\s+orders\\.orders\\b", Pattern.CASE_INSENSITIVE);
  /** What an UPDATE of an order sets: one column, and the statement goes on with WHERE. */
  private static final Pattern SETS =
      Pattern.compile(
          "\\bUPDATE\\s+orders\\.orders\\s+SET\\s+(\\w+)\\s*=\\s*'\\w+'\\s+WHERE\\b", Pattern.CASE_INSENSITIVE);

  private static final Pattern ADDS_A_MOVE =
      Pattern.compile("\\bINSERT\\s+INTO\\s+orders\\.order_status_history\\b", Pattern.CASE_INSENSITIVE);

  /** A1 */
  @Test
  void onlyOrderStatesWritesAMove() {
    noClasses()
        .that()
        .doNotBelongToAnyOf(OrderStates.class)
        .should()
        .callMethod(StatusHistory.class, "write", Move.class, Instant.class)
        .because("each move must pass the table, the race and the key, and leave its event and audit entry")
        .check(SHOP);
  }

  /** A1: otherwise the rule above would hold for a method that nobody calls any more. */
  @Test
  void orderStatesDoesWriteThem() {
    classes()
        .that()
        .belongToAnyOf(OrderStates.class)
        .should()
        .callMethod(StatusHistory.class, "write", Move.class, Instant.class)
        .check(SHOP);
  }

  /**
   * A2: eight statements of the shop's code change an order, and only its payment status: once its payment is captured
   * (#139), and once its time to pay ran out (#142), each only while the order waits for it, while the money of an
   * order paid online and since cancelled, sent back or returned goes back (#145), once the courier paid the shop the
   * cash of an order in cash at its shopper (#150), once the shop owes back the cash of a returned order in cash
   * (#401), and once an admin recorded that the shop paid it back (#402). The eighth also gives an order that comes back
   * with a late payment its new units (#144), only while it waits or was cancelled. Only two classes add rows to its
   * history.
   */
  @Test
  void noOtherCodeChangesAnOrderOrAddsAMove() {
    List<Path> code = javaOfTheShop();
    assertThat(code).as("the shop's Java code under %s", API).hasSizeGreaterThan(100);

    assertThat(code)
        .filteredOn(file -> CHANGES_AN_ORDER.matcher(read(file)).find())
        .extracting(file -> file.getFileName().toString())
        .containsExactly("OrderBook.java");
    assertThat(code)
        .filteredOn(file -> ADDS_A_MOVE.matcher(read(file)).find())
        .extracting(file -> file.getFileName().toString())
        .containsExactlyInAnyOrder("StatusHistory.java", "OrderBook.java");
    String book =
        read(API.resolve("order/src/main/java/com/polluxkart/order/internal/persistence/OrderBook.java"));
    assertThat(CHANGES_AN_ORDER.matcher(book).results().count()).as("eight statements change an order").isEqualTo(8);
    assertThat(SETS.matcher(book).results().map(set -> set.group(1)))
        .as("seven change only the payment status")
        .containsExactly(
            "payment_status",
            "payment_status",
            "payment_status",
            "payment_status",
            "payment_status",
            "payment_status",
            "payment_status");
    assertThat(count(book, "UPDATE orders.orders SET payment_status = 'CAPTURED', reservation_id = :reservation\n"))
        .as("the eighth, of a late payment that is kept, sets its units with it")
        .isOne();
    assertThat(book)
        .as("only while it waits or was cancelled, with its money not taken before")
        .contains("WHERE id = :order AND payment_method = 'ONLINE' AND status IN ('PENDING_PAYMENT', 'CANCELLED')\n")
        .contains("AND payment_status IN ('AWAITING', 'FAILED')\n");
    assertThat(book)
        .contains(
            "UPDATE orders.orders SET payment_status = 'CAPTURED' WHERE id = :order AND payment_status = 'AWAITING'\n")
        .contains("UPDATE orders.orders SET payment_status = 'FAILED'\n")
        .contains("WHERE id = :order AND status = 'PENDING_PAYMENT' AND payment_status = 'AWAITING'\n")
        .contains("UPDATE orders.orders SET payment_status = 'REFUND_PENDING'\n")
        .contains("UPDATE orders.orders SET payment_status = 'REFUNDED'\n")
        .contains("UPDATE orders.orders SET payment_status = 'COD_COLLECTED'\n");
    assertThat(book)
        .as("the cash only of an order in cash at its shopper, while it is to come")
        .contains("WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_PENDING'\n")
        .contains("AND status IN ('DELIVERED', 'RETURN_REQUESTED', 'RETURNED')\n");
    assertThat(book)
        .as("cash is owed only once collected, and only of a returned order in cash (#401)")
        .contains(
            "WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_COLLECTED'\n"
                + "                   AND status = 'RETURNED'\n");
    assertThat(count(book, "UPDATE orders.orders SET payment_status = 'REFUNDED'\n"))
        .as("one of a refund online, and one of cash paid back")
        .isEqualTo(2);
    assertThat(book)
        .as("cash is paid back only once owed, and only of a returned order in cash (#402)")
        .contains(
            "WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'REFUND_PENDING'\n"
                + "                   AND status = 'RETURNED'\n");
    assertThat(count(book, "WHERE id = :order AND payment_method = 'ONLINE' AND status IN ('CANCELLED', 'RTO', 'RETURNED')\n"))
        .as("only an order paid online that does not go on gets its money back")
        .isEqualTo(2);
    assertThat(ADDS_A_MOVE.matcher(book).results().count()).as("OrderBook adds the first row only").isEqualTo(1);
    assertThat(book).contains("VALUES (:order, NULL, :status, 'SHOPPER', :user, :at)");
  }

  private static long count(String text, String part) {
    return text.split(Pattern.quote(part), -1).length - 1L;
  }

  private static List<Path> javaOfTheShop() {
    try (Stream<Path> files = Files.walk(API)) {
      return files
          .filter(file -> file.toString().endsWith(".java"))
          .filter(file -> file.toString().contains("/src/main/java/"))
          .filter(file -> !file.toString().contains("/target/"))
          .toList();
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }
}
