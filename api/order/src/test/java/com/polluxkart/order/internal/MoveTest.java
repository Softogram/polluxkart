package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A move that somebody asks for, and who they are. The ids are those of the test plan. */
class MoveTest {

  private static final OrderId ORDER = new OrderId(UUID.randomUUID());
  private static final UserId PRIYA = new UserId(UUID.randomUUID());

  private static Move cancelling(String note) {
    return new Move(
        ORDER, OrderStatus.CONFIRMED, OrderStatus.CANCELLED, Mover.admin(PRIYA), note, UUID.randomUUID());
  }

  /** U4 */
  @Test
  void aNoteLosesTheSpacesAtItsEndsAndANoteOfSpacesIsNone() {
    assertThat(cancelling("  The courier lost it.\n").note()).isEqualTo("The courier lost it.");
    assertThat(cancelling(" \t\n ").note()).isNull();
    assertThat(cancelling("").note()).isNull();
    assertThat(cancelling(null).note()).isNull();
  }

  /** U4: the length counts characters, so a note in Hindi is as long as it looks. */
  @Test
  void aNoteHasFiveHundredCharactersAtMost() {
    assertThat(cancelling("a".repeat(500)).note()).hasSize(500);
    String hindi = "न".repeat(500);
    assertThat(cancelling(hindi).note()).isEqualTo(hindi);
    String faces = "\uD83D\uDE00".repeat(500);
    assertThat(cancelling(faces).note()).isEqualTo(faces);
    assertThatThrownBy(() -> cancelling("a".repeat(501)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("500");
    assertThatThrownBy(() -> cancelling("\uD83D\uDE00".repeat(501))).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aMoveNamesItsOrderBothStatusesItsMoverAndItsKey() {
    UUID key = UUID.randomUUID();
    Mover admin = Mover.admin(PRIYA);

    assertThatThrownBy(() -> new Move(null, OrderStatus.CONFIRMED, OrderStatus.PACKED, admin, null, key))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new Move(ORDER, null, OrderStatus.PACKED, admin, null, key))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new Move(ORDER, OrderStatus.CONFIRMED, null, admin, null, key))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new Move(ORDER, OrderStatus.CONFIRMED, OrderStatus.PACKED, null, null, key))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new Move(ORDER, OrderStatus.CONFIRMED, OrderStatus.PACKED, admin, null, null))
        .isInstanceOf(NullPointerException.class);
  }

  /**
   * U4 of #455: a move that delivers a parcel, of the sale or of the replacement, gives the day of its delivery, and no
   * other move gives one: a declined return moves to DELIVERED too and delivers nothing.
   */
  @Test
  void aDeliveryGivesItsDayAndNoOtherMoveDoes() {
    UUID key = UUID.randomUUID();
    Mover admin = Mover.admin(PRIYA);
    LocalDate day = LocalDate.parse("2027-01-01");

    Move delivered = Move.delivery(ORDER, OrderStatus.SHIPPED, OrderStatus.DELIVERED, admin, day, key);
    Move replaced = Move.delivery(ORDER, OrderStatus.REPLACEMENT_SHIPPED, OrderStatus.REPLACED, admin, day, key);

    assertThat(delivered.deliveredOn()).isEqualTo(day);
    assertThat(delivered.note()).isNull();
    assertThat(replaced.deliveredOn()).isEqualTo(day);
    assertThatThrownBy(() -> new Move(ORDER, OrderStatus.SHIPPED, OrderStatus.DELIVERED, admin, null, key))
        .as("a delivery without its day")
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new Move(ORDER, OrderStatus.REPLACEMENT_SHIPPED, OrderStatus.REPLACED, admin, null, key))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> Move.delivery(ORDER, OrderStatus.RETURN_REQUESTED, OrderStatus.DELIVERED, admin, day, key))
        .as("a declined return")
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Move.delivery(ORDER, OrderStatus.PACKED, OrderStatus.SHIPPED, admin, day, key))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Move.delivery(ORDER, OrderStatus.SHIPPED, OrderStatus.DELIVERED, admin, null, key))
        .isInstanceOf(NullPointerException.class);
  }

  /** U5 */
  @Test
  void theShopperAndAnAdminHaveAnAccountAndTheShopHasNone() {
    assertThatThrownBy(() -> new Mover(Mover.Kind.SHOPPER, null)).hasMessageContaining("needs an account");
    assertThatThrownBy(() -> new Mover(Mover.Kind.ADMIN, null)).hasMessageContaining("needs an account");
    assertThatThrownBy(() -> new Mover(Mover.Kind.SYSTEM, PRIYA)).hasMessageContaining("has no account");
    assertThatThrownBy(() -> new Mover(null, PRIYA)).isInstanceOf(IllegalArgumentException.class);
  }

  /** U6 */
  @Test
  void eachMoverIsTheActorOfItsAuditEntry() {
    assertThat(Mover.shopper(PRIYA).actor()).isEqualTo(Actor.customer(PRIYA));
    assertThat(Mover.admin(PRIYA).actor()).isEqualTo(Actor.admin(PRIYA));
    assertThat(Mover.shop().actor()).isEqualTo(new Actor(Actor.Kind.SHOP, null));
  }
}
