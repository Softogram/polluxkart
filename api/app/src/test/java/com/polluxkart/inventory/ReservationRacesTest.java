package com.polluxkart.inventory;

import static com.polluxkart.inventory.Storeroom.atOnce;
import static com.polluxkart.inventory.Storeroom.forANewOrder;
import static com.polluxkart.inventory.Storeroom.line;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.internal.Cause;
import com.polluxkart.inventory.internal.InventoryErrorCode;
import com.polluxkart.inventory.internal.StockAdmin;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Many orders, and admins, at the same moment. Every race starts behind one gate, runs several rounds with
 * fresh stock, and checks that both outcomes happened, so that "nothing happened" never reads as "the limit
 * held".
 */
@IntegrationTest
class ReservationRacesTest {

  private static final int ROUNDS = 5;

  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;
  @Autowired private StockAdmin admins;

  private Storeroom room;

  @BeforeEach
  void open() {
    room = new Storeroom(database, inventory);
  }

  @Test
  void fiftyOrdersForTheLastFiveUnits() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId sku = room.with(5);

      List<Reservation> answers = atOnce(50, i -> () -> room.reserve(line(sku, 1)));

      assertThat(answers)
          .filteredOn(answer -> answer.outcome() == ReservationOutcome.RESERVED)
          .as("orders that got one of the last 5 units in round %d. More than 5 means that a shopper paid"
              + " for a phone the shop cannot send", round)
          .hasSize(5);
      assertThat(answers)
          .filteredOn(answer -> answer.outcome() == ReservationOutcome.OUT_OF_STOCK)
          .hasSize(45)
          .allSatisfy(answer -> assertThat(answer.outOfStock()).containsExactly(sku));
      assertThat(room.numbers(sku)).isEqualTo("5 on hand, 5 held");
      assertThat(room.reservationsOf(sku)).isEqualTo(5);
      room.assertAddsUp(sku);
    }
  }

  @Test
  void twentyOrdersOfTwoForTheLastSeven() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId sku = room.with(7);

      List<Reservation> answers = atOnce(20, i -> () -> room.reserve(line(sku, 2)));

      assertThat(answers)
          .filteredOn(answer -> answer.outcome() == ReservationOutcome.RESERVED)
          .as("orders of 2 that the last 7 units can serve, in round %d", round)
          .hasSize(3);
      assertThat(room.numbers(sku)).isEqualTo("7 on hand, 6 held");
      room.assertAddsUp(sku);
    }
  }

  /**
   * Every one of them locks both stock rows, so they wait for each other all the time. Versions on either
   * side of the first bit make Java's order of ids and PostgreSQL's disagree, and the releases name
   * reservations whose lines were asked for the other way round.
   */
  @Test
  void ordersAndReleasesInEveryOrderOfLinesNeverWaitForEachOtherForEver() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId a = room.withFirstBit(true, 100);
      SkuId b = room.withFirstBit(false, 100);
      List<ReservationId> made = new ArrayList<>();
      for (int i = 0; i < 10; i++) {
        Reservation reservation =
            i % 2 == 0 ? room.reserve(line(a, 1), line(b, 1)) : room.reserve(line(b, 1), line(a, 1));
        made.add(reservation.id());
      }

      List<Boolean> done =
          atOnce(
              30,
              i ->
                  switch (i % 3) {
                    case 0 -> () -> reserved(room.reserve(line(a, 1), line(b, 1)));
                    case 1 -> () -> reserved(room.reserve(line(b, 1), line(a, 1)));
                    default -> () -> inventory.release(made.get(i / 3)).outcome() == MoveOutcome.DONE;
                  });

      assertThat(done).hasSize(30).containsOnly(true);
      assertThat(room.numbers(a)).isEqualTo("100 on hand, 20 held");
      assertThat(room.numbers(b)).isEqualTo("100 on hand, 20 held");
      room.assertAddsUp(a);
      room.assertAddsUp(b);
    }
  }

  @Test
  void adminsAndOrdersAtOnceNeverBreakTheNumbers() throws Exception {
    var admin = new UserId(UUID.randomUUID());
    int done = 0;
    int refused = 0;
    for (int round = 0; round < ROUNDS; round++) {
      SkuId sku = room.with(6);
      Reservation before = room.reserve(line(sku, 2));
      assertThat(before.outcome()).isEqualTo(ReservationOutcome.RESERVED);

      List<Boolean> outcomes =
          atOnce(
              13,
              i ->
                  switch (i) {
                    case 0, 1, 2, 3, 4, 5 -> () -> adjusted(admin, sku, -2);
                    case 6, 7 ->
                        () -> {
                          admins.receive(admin, sku.value(), UUID.randomUUID(), 2, null);
                          return true;
                        };
                    case 8, 9, 10, 11 ->
                        () -> room.reserve(line(sku, 2)).outcome() == ReservationOutcome.RESERVED;
                    default ->
                        () -> inventory.release(before.id()).outcome() == MoveOutcome.DONE;
                  });

      done += (int) outcomes.stream().filter(yes -> yes).count();
      refused += (int) outcomes.stream().filter(yes -> !yes).count();
      room.assertAddsUp(sku);
    }
    // Together they ask for more than there is, so some must have been refused.
    assertThat(done).isPositive();
    assertThat(refused).isPositive();
  }

  @Test
  void tenRequestsWithOneKeyAtOnceHoldOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId a = room.with(10);
      SkuId b = room.with(10);
      ReserveStock command = forANewOrder(line(a, 2), line(b, 1));

      List<Reservation> answers = atOnce(10, i -> () -> inventory.reserve(command));

      assertThat(answers.getFirst().outcome()).isEqualTo(ReservationOutcome.RESERVED);
      assertThat(answers).containsOnly(answers.getFirst());
      assertThat(room.numbers(a)).isEqualTo("10 on hand, 2 held");
      assertThat(room.numbers(b)).isEqualTo("10 on hand, 1 held");
      assertThat(room.reservationsOfOrder(command.order())).isEqualTo(1);
      assertThat(room.history(a)).hasSize(2);
    }
  }

  /** A mistake of the caller: one key for ten orders, at the same moment. Only the key keeps them apart. */
  @Test
  void oneKeyForTenOrdersAtOnceHoldsForOne() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId sku = room.with(100);
      UUID key = UUID.randomUUID();

      List<String> answers =
          atOnce(
              10,
              i ->
                  () -> {
                    try {
                      var command =
                          new ReserveStock(
                              key, new OrderId(UUID.randomUUID()), List.of(line(sku, 1)), 30);
                      return inventory.reserve(command).outcome().name();
                    } catch (ServiceException refused) {
                      return refused.errorCode().code();
                    }
                  });

      assertThat(answers).containsOnlyOnce("RESERVED");
      assertThat(answers).filteredOn("idempotency_key_reused"::equals).hasSize(9);
      assertThat(room.numbers(sku)).isEqualTo("100 on hand, 1 held");
    }
  }

  @Test
  void tenRequestsWithOneKeyForTheLastUnitsAtOnceHoldThemOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId sku = room.with(3);
      ReserveStock command = forANewOrder(line(sku, 3));

      List<Reservation> answers = atOnce(10, i -> () -> inventory.reserve(command));

      assertThat(answers)
          .as("a request sent again is never refused for the units that it took itself")
          .allSatisfy(answer -> assertThat(answer.outcome()).isEqualTo(ReservationOutcome.RESERVED))
          .containsOnly(answers.getFirst());
      assertThat(room.numbers(sku)).isEqualTo("3 on hand, 3 held");
    }
  }

  @Test
  void tenReleasesAtOnceGiveTheUnitsBackOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId a = room.with(5);
      SkuId b = room.with(5);
      ReservationId id = room.reserve(line(a, 2), line(b, 1)).id();

      List<ReservationMove> answers = atOnce(10, i -> () -> inventory.release(id));

      assertThat(answers).containsOnly(new ReservationMove(MoveOutcome.DONE, ReservationStatus.RELEASED));
      assertThat(room.numbers(a)).isEqualTo("5 on hand, 0 held");
      assertThat(room.numbers(b)).isEqualTo("5 on hand, 0 held");
      assertThat(room.history(a)).containsOnlyOnce("RELEASE 0 -2 then 5 0").hasSize(3);
      room.assertAddsUp(a);
    }
  }

  @Test
  void tenConsumesAtOnceTakeTheUnitsOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      SkuId a = room.with(5);
      SkuId b = room.with(5);
      ReservationId id = room.reserve(line(a, 2), line(b, 1)).id();
      inventory.commit(id);

      List<ReservationMove> answers = atOnce(10, i -> () -> inventory.consume(id));

      assertThat(answers).containsOnly(new ReservationMove(MoveOutcome.DONE, ReservationStatus.CONSUMED));
      assertThat(room.numbers(a)).isEqualTo("3 on hand, 0 held");
      assertThat(room.numbers(b)).isEqualTo("4 on hand, 0 held");
      assertThat(room.history(a)).hasSize(3);
      room.assertAddsUp(b);
    }
  }

  @Test
  void aCommitAndAReleaseAtOnceLeaveItReleased() throws Exception {
    int commitsFirst = 0;
    int releasesFirst = 0;
    for (int round = 0; round < 2 * ROUNDS; round++) {
      SkuId sku = room.with(5);
      ReservationId id = room.reserve(line(sku, 2)).id();

      List<ReservationMove> answers =
          atOnce(2, i -> i == 0 ? () -> inventory.commit(id) : () -> inventory.release(id));

      assertThat(answers.get(1)).isEqualTo(new ReservationMove(MoveOutcome.DONE, ReservationStatus.RELEASED));
      if (answers.getFirst().outcome() == MoveOutcome.DONE) {
        assertThat(answers.getFirst().status()).isEqualTo(ReservationStatus.COMMITTED);
        commitsFirst++;
      } else {
        assertThat(answers.getFirst().status()).isEqualTo(ReservationStatus.RELEASED);
        releasesFirst++;
      }
      assertThat(room.statusOf(id.value())).isEqualTo("RELEASED");
      assertThat(room.numbers(sku)).isEqualTo("5 on hand, 0 held");
      assertThat(room.history(sku)).hasSize(3);
    }
    assertThat(commitsFirst + releasesFirst).isEqualTo(2 * ROUNDS);
  }

  private static boolean reserved(Reservation answer) {
    return answer.outcome() == ReservationOutcome.RESERVED;
  }

  /** Done, or refused because too few units are free. Any other refusal fails the test. */
  private boolean adjusted(UserId admin, SkuId sku, int change) {
    try {
      admins.adjust(admin, sku.value(), UUID.randomUUID(), change, Cause.LOST, null);
      return true;
    } catch (ServiceException refused) {
      assertThat(refused.errorCode()).isEqualTo(InventoryErrorCode.STOCK_TOO_LOW);
      return false;
    }
  }
}
