package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.internal.Move;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules of the contract and of the moves, without a database. */
class ReservationRulesTest {

  private static final UUID KEY = UUID.randomUUID();
  private static final OrderId ORDER = new OrderId(UUID.randomUUID());

  @Test
  void aRequestHasOneToAHundredLines() {
    assertThatThrownBy(() -> new ReserveStock(KEY, ORDER, List.of(), 30))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ReserveStock(KEY, ORDER, lines(101), 30))
        .isInstanceOf(IllegalArgumentException.class);

    assertThatCode(() -> new ReserveStock(KEY, ORDER, lines(1), 30)).doesNotThrowAnyException();
    assertThatCode(() -> new ReserveStock(KEY, ORDER, lines(100), 30)).doesNotThrowAnyException();
  }

  @Test
  void aRequestNamesEachVersionOnce() {
    var sku = new SkuId(UUID.randomUUID());

    assertThatThrownBy(
            () ->
                new ReserveStock(
                    KEY, ORDER, List.of(new ReserveStock.Line(sku, 1), new ReserveStock.Line(sku, 2)), 30))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("came twice");
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, 10_001})
  void aLineHoldsOneToTenThousandUnits(int units) {
    var sku = new SkuId(UUID.randomUUID());

    assertThatThrownBy(() -> new ReserveStock.Line(sku, units)).isInstanceOf(IllegalArgumentException.class);
    assertThatCode(() -> new ReserveStock.Line(sku, 1)).doesNotThrowAnyException();
    assertThatCode(() -> new ReserveStock.Line(sku, 10_000)).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -30, 61})
  void aHoldLastsOneToSixtyMinutes(int minutes) {
    assertThatThrownBy(() -> new ReserveStock(KEY, ORDER, lines(1), minutes))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatCode(() -> new ReserveStock(KEY, ORDER, lines(1), 1)).doesNotThrowAnyException();
    assertThatCode(() -> new ReserveStock(KEY, ORDER, lines(1), 60)).doesNotThrowAnyException();
  }

  @Test
  void anAnswerThatDoesNotFitItsOutcomeIsRefused() {
    var id = new ReservationId(UUID.randomUUID());
    var until = Instant.parse("2026-12-21T10:30:00Z");
    var sku = new SkuId(UUID.randomUUID());

    for (ReservationOutcome made : List.of(ReservationOutcome.RESERVED, ReservationOutcome.RELEASED)) {
      assertThatThrownBy(() -> new Reservation(made, null, until, List.of()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Reservation(made, id, null, List.of()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Reservation(made, id, until, List.of(sku)))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatCode(() -> new Reservation(made, id, until, List.of())).doesNotThrowAnyException();
    }
    var out = ReservationOutcome.OUT_OF_STOCK;
    assertThatThrownBy(() -> new Reservation(out, null, null, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Reservation(out, id, null, List.of(sku)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Reservation(out, null, until, List.of(sku)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatCode(() -> Reservation.outOfStock(List.of(sku))).doesNotThrowAnyException();
  }

  /**
   * Every pair of a move and a status, generated from the enums, so that a new status fails here until
   * somebody says what each move does from it. The table of the design, row by row.
   */
  @Test
  void everyMoveFromEveryStatus() {
    Map<Move, Map<ReservationStatus, String>> table =
        Map.of(
            Move.COMMIT,
            Map.of(
                ReservationStatus.ACTIVE, "moves",
                ReservationStatus.COMMITTED, "DONE COMMITTED",
                ReservationStatus.RELEASED, "NOT_ALLOWED RELEASED",
                ReservationStatus.CONSUMED, "DONE CONSUMED",
                // A parcel came back, or a return was accepted, only after it was committed and consumed (#152, #401).
                ReservationStatus.SENT_BACK, "DONE SENT_BACK",
                ReservationStatus.RETURNED, "DONE RETURNED"),
            Move.RELEASE,
            Map.of(
                ReservationStatus.ACTIVE, "moves",
                ReservationStatus.COMMITTED, "moves",
                ReservationStatus.RELEASED, "DONE RELEASED",
                ReservationStatus.CONSUMED, "NOT_ALLOWED CONSUMED",
                ReservationStatus.SENT_BACK, "NOT_ALLOWED SENT_BACK",
                ReservationStatus.RETURNED, "NOT_ALLOWED RETURNED"),
            Move.CONSUME,
            Map.of(
                ReservationStatus.ACTIVE, "NOT_ALLOWED ACTIVE",
                ReservationStatus.COMMITTED, "moves",
                ReservationStatus.RELEASED, "NOT_ALLOWED RELEASED",
                ReservationStatus.CONSUMED, "DONE CONSUMED",
                ReservationStatus.SENT_BACK, "DONE SENT_BACK",
                ReservationStatus.RETURNED, "DONE RETURNED"),
            Move.SEND_BACK,
            Map.of(
                ReservationStatus.ACTIVE, "NOT_ALLOWED ACTIVE",
                ReservationStatus.COMMITTED, "NOT_ALLOWED COMMITTED",
                ReservationStatus.RELEASED, "NOT_ALLOWED RELEASED",
                ReservationStatus.CONSUMED, "moves",
                ReservationStatus.SENT_BACK, "DONE SENT_BACK",
                // X4 of #401: units come back one way only, the way their order came back.
                ReservationStatus.RETURNED, "NOT_ALLOWED RETURNED"),
            Move.TAKE_BACK,
            Map.of(
                ReservationStatus.ACTIVE, "NOT_ALLOWED ACTIVE",
                ReservationStatus.COMMITTED, "NOT_ALLOWED COMMITTED",
                ReservationStatus.RELEASED, "NOT_ALLOWED RELEASED",
                ReservationStatus.CONSUMED, "moves",
                ReservationStatus.SENT_BACK, "NOT_ALLOWED SENT_BACK",
                ReservationStatus.RETURNED, "DONE RETURNED"));
    var seen = new ArrayList<String>();

    for (Move move : Move.values()) {
      for (ReservationStatus status : ReservationStatus.values()) {
        String expected = table.get(move).get(status);
        assertThat(expected).as("what %s does from %s", move, status).isNotNull();
        if (expected.equals("moves")) {
          assertThat(move.from()).contains(status);
          assertThatThrownBy(() -> move.answerAt(status)).isInstanceOf(IllegalArgumentException.class);
        } else {
          assertThat(move.from()).doesNotContain(status);
          ReservationMove answer = move.answerAt(status);
          assertThat(answer.outcome() + " " + answer.status()).isEqualTo(expected);
        }
        seen.add(move + " " + status);
      }
    }
    assertThat(seen).hasSize(Move.values().length * ReservationStatus.values().length);
    assertThat(Move.COMMIT.to()).isEqualTo(ReservationStatus.COMMITTED);
    assertThat(Move.RELEASE.to()).isEqualTo(ReservationStatus.RELEASED);
    assertThat(Move.CONSUME.to()).isEqualTo(ReservationStatus.CONSUMED);
    assertThat(Move.SEND_BACK.to()).isEqualTo(ReservationStatus.SENT_BACK);
    assertThat(Move.TAKE_BACK.to()).isEqualTo(ReservationStatus.RETURNED);
    // No move leads back to where a reservation begins.
    assertThat(
            EnumSet.of(
                Move.COMMIT.to(), Move.RELEASE.to(), Move.CONSUME.to(), Move.SEND_BACK.to(), Move.TAKE_BACK.to()))
        .doesNotContain(ReservationStatus.ACTIVE);
    assertThat(MoveOutcome.values()).hasSize(2);
  }

  private static List<ReserveStock.Line> lines(int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> new ReserveStock.Line(new SkuId(UUID.randomUUID()), 1))
        .toList();
  }
}
