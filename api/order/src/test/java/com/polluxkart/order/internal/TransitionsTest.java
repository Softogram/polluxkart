package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderPacked;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.api.OrderReplacementShipped;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.api.OrderShipped;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The transition table against a matrix of every pair of statuses, written out here apart from the table, so that
 * the test is no copy of the code. The ids are those of the test plan.
 */
class TransitionsTest {

  /**
   * Who may make each move: {@code S} the shopper, {@code A} an admin, {@code Y} the shop itself, and {@code !} after a
   * letter when that mover must say why. {@code -} is a move that nobody makes. A new status needs a row and a column
   * here, which classifies every move from and to it.
   */
  private static final String MATRIX =
      """
      from/to             PENDING_PAYMENT CONFIRMED PACKED SHIPPED DELIVERED RTO RETURN_REQUESTED RETURNED REPLACEMENT_DUE REPLACEMENT_SHIPPED REPLACED CANCELLED
      PENDING_PAYMENT     -               Y         -      -       -         -   -                -        -               -                   -        Y+S
      CONFIRMED           -               -         A      -       -         -   -                -        -               -                   -        S+A!
      PACKED              -               -         -      A       -         -   -                -        -               -                   -        A!
      SHIPPED             -               -         -      -       A         A   -                -        -               -                   -        -
      DELIVERED           -               -         -      -       -         -   A                -        -               -                   -        -
      RTO                 -               -         -      -       -         -   -                -        -               -                   -        -
      RETURN_REQUESTED    -               -         -      -       A!        -   -                A        A               -                   -        -
      RETURNED            -               -         -      -       -         -   -                -        -               -                   -        -
      REPLACEMENT_DUE     -               -         -      -       -         -   -                -        -               A                   -        -
      REPLACEMENT_SHIPPED -               -         -      -       -         -   -                -        -               -                   A        -
      REPLACED            -               -         -      -       -         -   -                -        -               -                   -        -
      CANCELLED           -               Y         -      -       -         -   -                -        -               -                   -        -
      """;

  private static final Map<Character, Mover.Kind> LETTERS =
      Map.of('S', Mover.Kind.SHOPPER, 'A', Mover.Kind.ADMIN, 'Y', Mover.Kind.SYSTEM);

  /** One cell: who may make the move, and who must say why. */
  private record Cell(Set<Mover.Kind> may, Set<Mover.Kind> sayWhy) {}

  private static final OrderId ORDER = new OrderId(UUID.randomUUID());
  private static final UserId SHOPPER = new UserId(UUID.randomUUID());
  private static final Instant AT = Instant.parse("2026-12-22T10:15:00Z");
  private static final UUID MOVE = UUID.randomUUID();
  private static final LocalDate DAY = LocalDate.parse("2026-12-20");

  /** U1: the matrix has a row and a column for each status, in the order of the enum, and for nothing else. */
  @Test
  void theMatrixClassifiesEveryPairOfStatuses() {
    List<String> lines = MATRIX.lines().filter(line -> !line.isBlank()).toList();
    List<String> statuses = Arrays.stream(OrderStatus.values()).map(Enum::name).toList();

    assertThat(List.of(lines.get(0).trim().split("\\s+")).subList(1, lines.get(0).trim().split("\\s+").length))
        .as("the columns of MATRIX. A new status needs a column: classify every move to it")
        .isEqualTo(statuses);
    assertThat(lines.subList(1, lines.size()).stream().map(line -> line.trim().split("\\s+")[0]).toList())
        .as("the rows of MATRIX. A new status needs a row: classify every move from it")
        .isEqualTo(statuses);
    assertThat(lines.subList(1, lines.size()))
        .allSatisfy(line -> assertThat(line.trim().split("\\s+")).hasSize(statuses.size() + 1));
  }

  /** U1: each of the 432 moves, of 12 statuses to 12 by 3 movers, is allowed exactly when the matrix says so, and needs a note exactly where it says. */
  @Test
  void everyMoveOfEveryMoverIsAllowedExactlyWhereTheMatrixSays() {
    Map<OrderStatus, Map<OrderStatus, Cell>> matrix = matrix();
    int allowed = 0;
    for (OrderStatus from : OrderStatus.values()) {
      for (OrderStatus to : OrderStatus.values()) {
        Cell cell = matrix.get(from).get(to);
        assertThat(cell).as("%s to %s is not classified in MATRIX", from, to).isNotNull();
        for (Mover.Kind mover : Mover.Kind.values()) {
          boolean may = cell.may().contains(mover);
          assertThat(Transitions.allowed(from, to, mover))
              .as("%s to %s by %s", from, to, mover)
              .matches(rule -> rule.isPresent() == may);
          if (may) {
            allowed++;
            assertThat(Transitions.allowed(from, to, mover).orElseThrow().needsNote(mover))
                .as("whether %s must say why %s to %s", mover, from, to)
                .isEqualTo(cell.sayWhy().contains(mover));
          }
        }
        assertThat(Transitions.between(from, to).isPresent())
            .as("a row for %s to %s", from, to)
            .isEqualTo(!cell.may().isEmpty());
      }
    }
    // Without this, a matrix that allowed nothing would pass with a table that allows nothing.
    assertThat(allowed).isEqualTo(17);
  }

  /**
   * U2: each row announces its own event, with the order, its number, its shopper and the time, and a cancel also with
   * the move and who made it (#137). A return asked for and declined also name the move (#151).
   */
  @Test
  void eachMoveAnnouncesItsOwnEvent() {
    Map<String, Object> expected = new HashMap<>();
    expected.put("PENDING_PAYMENT CONFIRMED", new OrderConfirmed(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("PENDING_PAYMENT CANCELLED", new OrderCancelled(ORDER, "PK2612-00042", SHOPPER, AT, "PENDING_PAYMENT", MOVE, "ADMIN"));
    expected.put("CANCELLED CONFIRMED", new OrderConfirmed(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("CONFIRMED PACKED", new OrderPacked(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("CONFIRMED CANCELLED", new OrderCancelled(ORDER, "PK2612-00042", SHOPPER, AT, "CONFIRMED", MOVE, "ADMIN"));
    expected.put("PACKED SHIPPED", new OrderShipped(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("PACKED CANCELLED", new OrderCancelled(ORDER, "PK2612-00042", SHOPPER, AT, "PACKED", MOVE, "ADMIN"));
    expected.put("SHIPPED DELIVERED", new OrderDelivered(ORDER, "PK2612-00042", SHOPPER, AT, DAY));
    expected.put("SHIPPED RTO", new OrderSentBack(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("DELIVERED RETURN_REQUESTED", new OrderReturnRequested(ORDER, "PK2612-00042", SHOPPER, AT, MOVE));
    expected.put("RETURN_REQUESTED RETURNED", new OrderReturned(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("RETURN_REQUESTED REPLACEMENT_DUE", new OrderReplacementDue(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put(
        "REPLACEMENT_DUE REPLACEMENT_SHIPPED", new OrderReplacementShipped(ORDER, "PK2612-00042", SHOPPER, AT));
    expected.put("REPLACEMENT_SHIPPED REPLACED", new OrderReplaced(ORDER, "PK2612-00042", SHOPPER, AT, DAY));
    expected.put("RETURN_REQUESTED DELIVERED", new OrderReturnDeclined(ORDER, "PK2612-00042", SHOPPER, AT, MOVE));

    Map<String, Object> announced =
        Transitions.TABLE.stream()
            .collect(
                Collectors.toMap(
                    rule -> rule.from() + " " + rule.to(),
                    rule ->
                        rule.announce()
                            .of(MOVE, Mover.Kind.ADMIN, ORDER, "PK2612-00042", SHOPPER, AT, dayOf(rule))));

    assertThat(announced).isEqualTo(expected);
  }

  /**
   * U5 of #455: exactly the two moves that deliver a parcel give the day on which the courier delivered it, and their
   * events carry it; a declined return moves to DELIVERED too and delivers nothing. A delivery without its day is a
   * mistake of the caller.
   */
  @Test
  void onlyADeliveryGivesItsDay() {
    assertThat(
            Transitions.TABLE.stream()
                .filter(rule -> Transitions.delivers(rule.from(), rule.to()))
                .map(rule -> rule.from() + " " + rule.to()))
        .containsExactly("SHIPPED DELIVERED", "REPLACEMENT_SHIPPED REPLACED");
    assertThat(Transitions.delivers(OrderStatus.RETURN_REQUESTED, OrderStatus.DELIVERED)).isFalse();
    for (Transitions.Rule rule : Transitions.TABLE) {
      if (Transitions.delivers(rule.from(), rule.to())) {
        assertThatThrownBy(
                () -> rule.announce().of(MOVE, Mover.Kind.ADMIN, ORDER, "PK2612-00042", SHOPPER, AT, null))
            .as(rule.from() + " " + rule.to())
            .isInstanceOf(NullPointerException.class);
      }
    }
  }

  /** The day of delivery that a move of this rule gives, as OrderStates hands it on: null for every other move. */
  private static LocalDate dayOf(Transitions.Rule rule) {
    return Transitions.delivers(rule.from(), rule.to()) ? DAY : null;
  }

  /** U2b: a cancel names whoever made it, so that what follows a shopper's own cancel knows it (#137). */
  @Test
  void aCancelNamesWhoMadeIt() {
    for (Transitions.Rule rule : Transitions.TABLE) {
      if (rule.to() != OrderStatus.CANCELLED) {
        continue;
      }
      for (Mover.Kind by : Mover.Kind.values()) {
        OrderCancelled cancelled =
            (OrderCancelled) rule.announce().of(MOVE, by, ORDER, "PK2612-00042", SHOPPER, AT, null);
        assertThat(cancelled.by()).isEqualTo(by.name());
        assertThat(cancelled.move()).isEqualTo(MOVE);
        assertThat(cancelled.byTheShopper()).isEqualTo(by == Mover.Kind.SHOPPER);
        // U5 of #153: what follows a person's cancel leaves out only the shop's own.
        assertThat(cancelled.byTheShop()).isEqualTo(by == Mover.Kind.SYSTEM);
      }
    }
    assertThat(OrderCancelled.MOVERS)
        .containsExactlyInAnyOrderElementsOf(Arrays.stream(Mover.Kind.values()).map(Enum::name).toList());
  }

  /** U1 of #153: exactly an admin's cancel gives a reason, which the shopper is told, of every move by every mover. */
  @Test
  void onlyAnAdminsCancelGivesAReason() {
    int reasons = 0;
    for (OrderStatus from : OrderStatus.values()) {
      for (OrderStatus to : OrderStatus.values()) {
        for (Mover.Kind mover : Mover.Kind.values()) {
          boolean admins = to == OrderStatus.CANCELLED && mover == Mover.Kind.ADMIN;
          assertThat(Transitions.needsReason(to, mover)).as("%s to %s by %s", from, to, mover).isEqualTo(admins);
          if (admins && Transitions.allowed(from, to, mover).isPresent()) {
            reasons++;
          }
        }
      }
    }
    assertThat(reasons).as("the admin's cancels of the table: from CONFIRMED and from PACKED").isEqualTo(2);
  }

  /** U2 of #153: a move with a reason is refused when it is built, unless it is an admin's cancel. */
  @Test
  void aReasonComesOnlyWithAnAdminsCancel() {
    UUID key = UUID.randomUUID();
    Mover admin = Mover.admin(SHOPPER);

    assertThat(
            new Move(ORDER, OrderStatus.PACKED, OrderStatus.CANCELLED, admin, "Damaged", CancelReason.OUT_OF_STOCK, key)
                .reason())
        .isEqualTo(CancelReason.OUT_OF_STOCK);
    assertThat(new Move(ORDER, OrderStatus.CONFIRMED, OrderStatus.CANCELLED, admin, "Asked", key).reason()).isNull();
    assertThatThrownBy(
            () ->
                new Move(
                    ORDER, OrderStatus.CONFIRMED, OrderStatus.PACKED, admin, null, CancelReason.OTHER, key))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("only an admin's cancel");
    assertThatThrownBy(
            () ->
                new Move(
                    ORDER,
                    OrderStatus.CONFIRMED,
                    OrderStatus.CANCELLED,
                    Mover.shopper(SHOPPER),
                    null,
                    CancelReason.SHOPPER_ASKED,
                    key))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new Move(
                    ORDER,
                    OrderStatus.PENDING_PAYMENT,
                    OrderStatus.CANCELLED,
                    Mover.shop(),
                    null,
                    CancelReason.OTHER,
                    key))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** U3: the table has each pair once, and its rows refuse what makes no sense. */
  @Test
  void eachPairStandsOnceAndEachRowChangesTheStatus() {
    assertThat(Transitions.TABLE.stream().map(rule -> rule.from() + " " + rule.to()).distinct())
        .hasSameSizeAs(Transitions.TABLE);
    assertThatThrownBy(
            () ->
                new Transitions.Rule(
                    OrderStatus.PACKED,
                    OrderStatus.PACKED,
                    Set.of(Mover.Kind.ADMIN),
                    Set.of(),
                    (move, by, order, number, shopper, at, deliveredOn) -> "nothing"))
        .hasMessageContaining("changes the status");
    assertThatThrownBy(
            () ->
                new Transitions.Rule(
                    OrderStatus.CONFIRMED,
                    OrderStatus.PACKED,
                    Set.of(Mover.Kind.ADMIN),
                    Set.of(Mover.Kind.SHOPPER),
                    (move, by, order, number, shopper, at, deliveredOn) -> "nothing"))
        .as("only somebody who may make a move must say why")
        .hasMessageContaining("may make the move");
    assertThatThrownBy(
            () ->
                new Transitions.Rule(
                    OrderStatus.CONFIRMED,
                    OrderStatus.PACKED,
                    Set.of(),
                    Set.of(),
                    (move, by, order, number, shopper, at, deliveredOn) -> "nothing"))
        .as("a move that nobody may make is no row")
        .hasMessageContaining("may make the move");
  }

  /**
   * U3: an order never waits for its payment again, and an order that ended stays as it is, but for a cancelled one
   * that a late payment brings back, by the shop alone (#144).
   */
  @Test
  void nothingLeadsBackToWaitingForThePaymentAndNothingLeavesAnEnd() {
    assertThat(Transitions.TABLE).noneMatch(rule -> rule.to() == OrderStatus.PENDING_PAYMENT);
    assertThat(Transitions.TABLE)
        .noneMatch(rule -> EnumSet.of(OrderStatus.RTO, OrderStatus.RETURNED).contains(rule.from()));
    assertThat(Transitions.TABLE)
        .filteredOn(rule -> rule.from() == OrderStatus.CANCELLED)
        .singleElement()
        .satisfies(
            rule -> {
              assertThat(rule.to()).isEqualTo(OrderStatus.CONFIRMED);
              assertThat(rule.by()).containsExactly(Mover.Kind.SYSTEM);
              assertThat(rule.mustSayWhy()).isEmpty();
            });
  }

  /** U3: every status but waiting for the payment is reached from an order as it is placed. */
  @Test
  void everyStatusIsReachedFromAPlacedOrder() {
    Set<OrderStatus> reached = EnumSet.of(OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED);
    var next = new ArrayDeque<>(reached);
    while (!next.isEmpty()) {
      OrderStatus from = next.poll();
      for (Transitions.Rule rule : Transitions.TABLE) {
        if (rule.from() == from && reached.add(rule.to())) {
          next.add(rule.to());
        }
      }
    }

    assertThat(reached).containsExactlyInAnyOrder(OrderStatus.values());
  }

  private static Map<OrderStatus, Map<OrderStatus, Cell>> matrix() {
    List<String> lines = MATRIX.lines().filter(line -> !line.isBlank()).toList();
    String[] columns = lines.get(0).trim().split("\\s+");
    Map<OrderStatus, Map<OrderStatus, Cell>> matrix = new HashMap<>();
    for (String line : lines.subList(1, lines.size())) {
      String[] cells = line.trim().split("\\s+");
      Map<OrderStatus, Cell> row = new HashMap<>();
      for (int column = 1; column < cells.length; column++) {
        row.put(OrderStatus.valueOf(columns[column]), cell(cells[column]));
      }
      matrix.put(OrderStatus.valueOf(cells[0]), row);
    }
    return matrix;
  }

  private static Cell cell(String text) {
    Set<Mover.Kind> may = EnumSet.noneOf(Mover.Kind.class);
    Set<Mover.Kind> sayWhy = EnumSet.noneOf(Mover.Kind.class);
    if (!text.equals("-")) {
      for (String mover : text.split("\\+")) {
        Mover.Kind kind = LETTERS.get(mover.charAt(0));
        assertThat(kind).as("a letter of MATRIX: %s", mover).isNotNull();
        may.add(kind);
        if (mover.endsWith("!")) {
          sayWhy.add(kind);
        }
      }
    }
    return new Cell(may, sayWhy);
  }
}
