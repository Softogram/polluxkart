package com.polluxkart.promotion.internal.persistence;

import com.polluxkart.promotion.api.RedemptionStatus;
import com.polluxkart.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The uses of coupons, one for each order that took one. A new use and a use given back change the coupon's count
 * of uses, by the triggers of the table and nothing else.
 */
@Repository
public class Redemptions {

  /** The use of one order. */
  public record Use(UUID orderId, UUID couponId, RedemptionStatus status) {}

  private final JdbcClient database;

  Redemptions(JdbcClient database) {
    this.database = database;
  }

  public Optional<Use> of(UUID order) {
    return database
        .sql("SELECT order_id, coupon_id, status FROM promotion.coupon_redemptions WHERE order_id = :order")
        .param("order", order)
        .query(Use.class)
        .optional();
  }

  /** The shopper's uses of the coupon that count: held or used. */
  public int usesOf(UUID coupon, UUID shopper) {
    return database
        .sql(
            """
            SELECT count(*) FROM promotion.coupon_redemptions
             WHERE coupon_id = :coupon AND user_id = :shopper AND status <> 'RELEASED'
            """)
        .param("coupon", coupon)
        .param("shopper", shopper)
        .query(Integer.class)
        .single();
  }

  /**
   * A new use, held until the moment given. The database refuses it when the coupon has no use left, or the shopper
   * none, so hold the coupon's row first and check both: then the refusal is only a second door.
   */
  public void hold(UUID order, UUID coupon, UUID shopper, Money discount, Instant now, Instant until) {
    database
        .sql(
            """
            INSERT INTO promotion.coupon_redemptions
                   (order_id, coupon_id, user_id, discount_paise, held_until, redeemed_at)
            VALUES (:order, :coupon, :shopper, :discount, :until, :now)
            """)
        .param("order", order)
        .param("coupon", coupon)
        .param("shopper", shopper)
        .param("discount", discount.paise())
        .param("until", Timestamp.from(until))
        .param("now", Timestamp.from(now))
        .update();
  }

  /**
   * Moves the use of an order to {@code to}, when it is in one of {@code from}. A release gives the use back to its
   * coupon.
   *
   * @return its status afterwards, also when it was in none of them. {@link RedemptionStatus#NONE} when the order took
   *     no coupon
   */
  public RedemptionStatus move(UUID order, List<RedemptionStatus> from, RedemptionStatus to, Instant now) {
    Optional<RedemptionStatus> moved =
        database
            .sql(
                """
                UPDATE promotion.coupon_redemptions
                   SET status = :to, released_at = CASE WHEN :to = 'RELEASED' THEN CAST(:now AS timestamptz) END
                 WHERE order_id = :order AND status IN (:from)
                RETURNING status
                """)
            .param("to", to.name())
            .param("now", Timestamp.from(now))
            .param("order", order)
            .param("from", from.stream().map(Enum::name).toList())
            .query(String.class)
            .optional()
            .map(RedemptionStatus::valueOf);
    return moved.orElseGet(() -> of(order).map(Use::status).orElse(RedemptionStatus.NONE));
  }

  /** Orders whose use is still held after its hold ended, the oldest first. */
  public List<UUID> heldPast(Instant now, int most) {
    return database
        .sql(
            """
            SELECT order_id FROM promotion.coupon_redemptions
             WHERE status = 'HELD' AND held_until < :now
             ORDER BY held_until
             LIMIT :most
            """)
        .param("now", Timestamp.from(now))
        .param("most", most)
        .query(UUID.class)
        .list();
  }

  /** Gives back the use of the order, when it is still held past its hold. Returns whether this did it. */
  public boolean expire(UUID order, Instant now) {
    return database
            .sql(
                """
                UPDATE promotion.coupon_redemptions SET status = 'RELEASED', released_at = :now
                 WHERE order_id = :order AND status = 'HELD' AND held_until < :now
                """)
            .param("now", Timestamp.from(now))
            .param("order", order)
            .update()
        == 1;
  }
}
