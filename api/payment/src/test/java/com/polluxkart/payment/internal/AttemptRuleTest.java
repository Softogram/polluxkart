package com.polluxkart.payment.internal;

import static com.polluxkart.payment.api.AttemptStatus.AUTHORIZED;
import static com.polluxkart.payment.api.AttemptStatus.CAPTURED;
import static com.polluxkart.payment.api.AttemptStatus.CREATED;
import static com.polluxkart.payment.api.AttemptStatus.CREATING;
import static com.polluxkart.payment.api.AttemptStatus.MISMATCHED;
import static com.polluxkart.payment.api.AttemptStatus.NOT_CREATED;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.NextAttempt;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Whether an order's next attempt may start (#141): N1 to N4 of docs/design/test/issue-141-retry-payment.md. One rule
 * for starting an attempt and for the order's page.
 */
class AttemptRuleTest {

  /** N1: no attempt yet. */
  @Test
  void anOrderWithoutAnAttemptCanStartOne() {
    assertThat(AttemptRule.next(0, List.of())).isEqualTo(NextAttempt.CAN_START);
  }

  /** N1: up to 9 attempts that hold no money, of any of the three kinds. */
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 5, 9})
  void fewerThanTenAttemptsWithoutMoneyCanStartTheNext(int made) {
    assertThat(AttemptRule.next(made, attempts(made, CREATING, CREATED, NOT_CREATED)))
        .isEqualTo(NextAttempt.CAN_START);
    assertThat(AttemptRule.next(made, Collections.nCopies(made, NOT_CREATED))).isEqualTo(NextAttempt.CAN_START);
    assertThat(AttemptRule.next(made, Collections.nCopies(made, CREATED))).isEqualTo(NextAttempt.CAN_START);
  }

  /** N2: ten attempts are every attempt. */
  @Test
  void tenAttemptsAreUsedUp() {
    assertThat(AttemptRule.next(10, attempts(10, CREATED, NOT_CREATED, CREATING)))
        .isEqualTo(NextAttempt.ATTEMPTS_USED_UP);
  }

  /** N3: an attempt with money, first, in the middle or last, with 1 or 10 attempts. */
  @ParameterizedTest
  @EnumSource(
      value = AttemptStatus.class,
      names = {"AUTHORIZED", "CAPTURED", "MISMATCHED"})
  void anAttemptWithMoneyIsBeingChecked(AttemptStatus paid) {
    assertThat(AttemptRule.next(1, List.of(paid))).isEqualTo(NextAttempt.BEING_CHECKED);
    for (int at : new int[] {0, 4, 9}) {
      var ten = attempts(10, CREATED, NOT_CREATED);
      ten.set(at, paid);
      assertThat(AttemptRule.next(10, ten)).as("%s at %d", paid, at).isEqualTo(NextAttempt.BEING_CHECKED);
      var three = attempts(3, NOT_CREATED);
      three.set(Math.min(at, 2), paid);
      assertThat(AttemptRule.next(3, three)).as("%s of three", paid).isEqualTo(NextAttempt.BEING_CHECKED);
    }
  }

  /** N3: the statuses that hold money are exactly those three. */
  @Test
  void onlyThoseThreeHoldMoney() {
    for (AttemptStatus status : AttemptStatus.values()) {
      boolean money = status == AUTHORIZED || status == CAPTURED || status == MISMATCHED;
      assertThat(AttemptRule.next(1, List.of(status)))
          .as(status.name())
          .isEqualTo(money ? NextAttempt.BEING_CHECKED : NextAttempt.CAN_START);
    }
  }

  /** N4: more than ten, as no database allows, are used up too. */
  @Test
  void moreThanTenAreUsedUp() {
    assertThat(AttemptRule.next(11, attempts(11, CREATED))).isEqualTo(NextAttempt.ATTEMPTS_USED_UP);
  }

  /** The count decides, not the length of the list, as the count is taken under the hold of the order's row. */
  @Test
  void theCountDecidesNotTheList() {
    assertThat(AttemptRule.next(10, List.of(CREATED))).isEqualTo(NextAttempt.ATTEMPTS_USED_UP);
    assertThat(AttemptRule.next(9, attempts(10, CREATED))).isEqualTo(NextAttempt.CAN_START);
  }

  /** So many attempts, taking the statuses in turn. */
  private static List<AttemptStatus> attempts(int made, AttemptStatus... inTurn) {
    var all = new ArrayList<AttemptStatus>();
    for (int i = 0; i < made; i++) {
      all.add(inTurn[i % inTurn.length]);
    }
    return all;
  }
}
