package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The cash of a returned order paid in cash on delivery, paid back by the shop and recorded by an admin (#402). An
 * order has one at most, and it changes only once: where the money went is forgotten when its shopper deletes the
 * account. The design: docs/design/low-level/issue-402-cash-paid-back.md.
 *
 * @param key the idempotency key of the admin's press, so that a repeat records nothing more
 * @param sent what the admin said was sent. Once forgotten, its UPI ID, account number and IFSC are null
 * @param by the admin who recorded it
 * @param at when it was recorded
 * @param forgottenAt when where it went was forgotten. Null while it is kept
 */
public record CashPayback(
    OrderId order, UUID key, Sent sent, UserId by, Instant at, @Nullable Instant forgottenAt) {

  public CashPayback {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(sent, "sent");
    Objects.requireNonNull(by, "by");
    Objects.requireNonNull(at, "at");
    if (forgottenAt != null && sent.kept()) {
      throw new IllegalArgumentException("a payback that was forgotten keeps nothing of where it went");
    }
    if (forgottenAt == null && !sent.kept()) {
      throw new IllegalArgumentException("a payback that was not forgotten keeps where it went");
    }
  }

  /**
   * What was sent, as the record keeps it.
   *
   * @param upiId for UPI, until forgotten
   * @param accountNumber for a bank transfer, until forgotten
   * @param ifsc for a bank transfer, until forgotten
   */
  public record Sent(
      Money amount,
      PaybackWay way,
      @Nullable String upiId,
      @Nullable String accountNumber,
      @Nullable String ifsc,
      String reference) {

    public Sent {
      Objects.requireNonNull(amount, "amount");
      Objects.requireNonNull(way, "way");
      Objects.requireNonNull(reference, "reference");
    }

    /** What the admin asked, as the record keeps it. */
    static Sent of(PaybackAsked asked) {
      return new Sent(
          asked.amount(), asked.way(), asked.upiId(), asked.accountNumber(), asked.ifsc(), asked.reference());
    }

    /** Whether it still says where the money went. */
    public boolean kept() {
      return upiId != null || accountNumber != null || ifsc != null;
    }
  }

  /**
   * Whether this record is what the admin asked: the same amount, way and reference, and, while it is kept, the same
   * place. A repeat after the shopper deleted the account is compared with what stayed.
   */
  boolean is(PaybackAsked asked) {
    Sent again = Sent.of(asked);
    if (forgottenAt != null) {
      return sent.amount().equals(again.amount())
          && sent.way() == again.way()
          && sent.reference().equals(again.reference());
    }
    return sent.equals(again);
  }

  /**
   * Whether an admin may record the payback of an order now: paid in cash, returned, and its cash owed. The one rule,
   * for the admin's page and for the request alike.
   */
  public static boolean mayRecord(PaymentMethod method, PaymentStatus payment, OrderStatus status) {
    return method == PaymentMethod.CASH_ON_DELIVERY
        && payment == PaymentStatus.REFUND_PENDING
        && status == OrderStatus.RETURNED;
  }
}
