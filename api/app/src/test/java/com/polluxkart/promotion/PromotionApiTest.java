package com.polluxkart.promotion;

import static com.polluxkart.promotion.Coupons.add;
import static com.polluxkart.promotion.Coupons.fixed;
import static com.polluxkart.promotion.Coupons.newCode;
import static com.polluxkart.promotion.Coupons.percent;
import static com.polluxkart.promotion.Coupons.read;
import static com.polluxkart.promotion.Coupons.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.api.RedeemCoupon;
import com.polluxkart.promotion.api.Redemption;
import com.polluxkart.promotion.api.RedemptionOutcome;
import com.polluxkart.promotion.api.RedemptionStatus;
import com.polluxkart.promotion.internal.CouponSweeper;
import com.polluxkart.promotion.internal.persistence.Redemptions;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What promotion promises the order service, against the real tables: a use is held once for an order, moves one
 * way, and counts exactly while it is held or used. The database keeps the count and the limits too, as a second
 * door behind the coupon's lock.
 */
@IntegrationTest
class PromotionApiTest {

  private static final Money GOODS = new Money(2_999_900);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PromotionApi promotion;
  @Autowired private Redemptions redemptions;

  private Browser admin;
  private UserId shopper;

  @BeforeEach
  void anAdminAndAShopper() {
    admin = people.admin(port).browser();
    shopper = new UserId(UUID.randomUUID());
  }

  @Test
  void aCheckGivesTheTermsOfACouponThatApplies() {
    String code = newCode();
    add(admin, code, with(percent(10), "maximumDiscountPaise", 50_000));

    CouponCheck check = promotion.check(shopper, " " + code.toLowerCase(java.util.Locale.ROOT) + " ", null);

    assertThat(check)
        .isEqualTo(CouponCheck.applies(code, new CouponTerms(CouponKind.PERCENT, 10, null, null, new Money(50_000))));
    assertThat(promotion.check(shopper, "NOSUCHCODE1", null).outcome()).isEqualTo(CouponOutcome.NOT_FOUND);
    assertThat(promotion.check(shopper, "no such code!", null).outcome())
        .as("not even of the form of a code")
        .isEqualTo(CouponOutcome.NOT_FOUND);
  }

  @Test
  void aUseIsHeldThenUsedThenGivenBackAndCountsWhileItLasts() {
    String code = newCode();
    String id = add(admin, code, with(fixed(50_000), "totalLimit", 10));
    OrderId order = new OrderId(UUID.randomUUID());

    assertThat(promotion.redeem(redeem(order, code, 50_000))).isEqualTo(Redemption.of(RedemptionOutcome.REDEEMED));
    assertThat(statusOf(order)).isEqualTo("HELD");
    assertThat(usesOf(id)).isEqualTo(1);

    assertThat(promotion.use(order)).isEqualTo(RedemptionStatus.USED);
    assertThat(promotion.use(order)).as("a second time").isEqualTo(RedemptionStatus.USED);
    assertThat(usesOf(id)).isEqualTo(1);

    assertThat(promotion.release(order)).isEqualTo(RedemptionStatus.RELEASED);
    assertThat(promotion.release(order)).as("a second time").isEqualTo(RedemptionStatus.RELEASED);
    assertThat(promotion.use(order)).as("a use given back is never used again").isEqualTo(RedemptionStatus.RELEASED);
    assertThat(usesOf(id)).isZero();
    assertThat(promotion.redeem(redeem(order, code, 50_000)))
        .as("the order's use was given back, so its run is over")
        .isEqualTo(Redemption.of(RedemptionOutcome.RELEASED));
    assertThat(usesOf(id)).isZero();
  }

  /** A repeat that takes over a run that died is not refused the last use, which its own order holds. */
  @Test
  void theOrderBeingPlacedDoesNotCountItsOwnHeldUse() {
    String code = newCode();
    add(admin, code, with(fixed(50_000), "totalLimit", 1));
    OrderId order = new OrderId(UUID.randomUUID());
    promotion.redeem(redeem(order, code, 50_000));

    assertThat(promotion.check(shopper, code, order).outcome()).isEqualTo(CouponOutcome.APPLIES);
    assertThat(promotion.check(shopper, code, new OrderId(UUID.randomUUID())).outcome())
        .as("another order of the shopper: the total comes first")
        .isEqualTo(CouponOutcome.USED_UP);
    assertThat(promotion.check(new UserId(UUID.randomUUID()), code, null).outcome())
        .as("somebody else")
        .isEqualTo(CouponOutcome.USED_UP);
    promotion.release(order);
    assertThat(promotion.check(shopper, code, order).outcome())
        .as("a use given back is no longer the order's")
        .isEqualTo(CouponOutcome.APPLIES);
  }

  @Test
  void anOrderThatNeverTookACouponHasNothingToMove() {
    OrderId nothing = new OrderId(UUID.randomUUID());

    assertThat(promotion.use(nothing)).isEqualTo(RedemptionStatus.NONE);
    assertThat(promotion.release(nothing)).isEqualTo(RedemptionStatus.NONE);
  }

  /** The key of a redemption is its order: a run that is repeated holds one use, whatever the coupon's state now. */
  @Test
  void theSameOrderRedeemsOnce() {
    String code = newCode();
    String id = add(admin, code, with(fixed(50_000), "totalLimit", 1));
    OrderId order = new OrderId(UUID.randomUUID());

    promotion.redeem(redeem(order, code, 50_000));
    Redemption again = promotion.redeem(redeem(order, code, 50_000));

    assertThat(again).as("its own use is the last one").isEqualTo(Redemption.of(RedemptionOutcome.REDEEMED));
    assertThat(usesOf(id)).isEqualTo(1);
    assertThat(rowsOf(order)).isEqualTo(1);
    String other = newCode();
    add(admin, other, fixed(10_000));
    assertThatThrownBy(() -> promotion.redeem(redeem(order, other, 10_000)))
        .as("an order takes one coupon")
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aRedemptionIsRefusedWithTheReasonAndHoldsNothing() {
    String code = newCode();
    String id = add(admin, code, with(with(fixed(50_000), "minimumOrderPaise", 3_000_000), "totalLimit", 1));

    assertThat(promotion.redeem(redeem(new OrderId(UUID.randomUUID()), code, 50_000)))
        .as("goods of Rs 29,999 below a minimum of Rs 30,000")
        .isEqualTo(Redemption.refused(CouponOutcome.BELOW_MINIMUM));
    assertThat(
            promotion.redeem(
                new RedeemCoupon(new OrderId(UUID.randomUUID()), shopper, "NOSUCHCODE1", GOODS, new Money(50_000))))
        .isEqualTo(Redemption.refused(CouponOutcome.NOT_FOUND));
    assertThat(usesOf(id)).isZero();
    assertThat(redemptionsOf(id)).isZero();
  }

  /** An admin changed what it takes off since the quote: the order would be placed at a price nobody saw. */
  @Test
  void anotherDiscountThanTheQuotesIsChangedAndHoldsNothing() {
    String code = newCode();
    String id = add(admin, code, percent(10));

    assertThat(promotion.redeem(redeem(new OrderId(UUID.randomUUID()), code, 299_989)))
        .isEqualTo(Redemption.of(RedemptionOutcome.CHANGED));
    assertThat(usesOf(id)).isZero();
    assertThat(promotion.redeem(redeem(new OrderId(UUID.randomUUID()), code, 299_990)))
        .isEqualTo(Redemption.of(RedemptionOutcome.REDEEMED));
  }

  @Test
  void aShopperUsesACouponAsOftenAsTheirLimitAndAgainAfterAUseIsGivenBack() {
    String code = newCode();
    add(admin, code, with(fixed(10_000), "perShopperLimit", 2));
    OrderId first = new OrderId(UUID.randomUUID());

    promotion.redeem(redeem(first, code, 10_000));
    promotion.redeem(redeem(new OrderId(UUID.randomUUID()), code, 10_000));

    assertThat(promotion.check(shopper, code, null).outcome()).isEqualTo(CouponOutcome.ALREADY_USED);
    assertThat(promotion.redeem(redeem(new OrderId(UUID.randomUUID()), code, 10_000)))
        .isEqualTo(Redemption.refused(CouponOutcome.ALREADY_USED));
    assertThat(promotion.check(new UserId(UUID.randomUUID()), code, null).outcome())
        .as("somebody else")
        .isEqualTo(CouponOutcome.APPLIES);
    promotion.release(first);
    assertThat(promotion.check(shopper, code, null).outcome()).isEqualTo(CouponOutcome.APPLIES);
  }

  /** A use whose order never came is given back after the hold of 30 minutes, and not before. */
  @Test
  void theSweeperGivesBackAHeldUseAfterItsHold() {
    String code = newCode();
    String id = add(admin, code, with(fixed(50_000), "totalLimit", 1));
    OrderId order = new OrderId(UUID.randomUUID());
    OrderId saved = new OrderId(UUID.randomUUID());
    String other = newCode();
    String otherId = add(admin, other, fixed(50_000));
    promotion.redeem(redeem(order, code, 50_000));
    promotion.redeem(redeem(saved, other, 50_000));
    promotion.use(saved);

    CouponSweeper.runLater(redemptions, Duration.ofMinutes(29));
    assertThat(statusOf(order)).as("not before the hold ends").isEqualTo("HELD");
    assertThat(promotion.check(shopper, code, null).outcome()).isEqualTo(CouponOutcome.USED_UP);

    CouponSweeper.runLater(redemptions, Duration.ofMinutes(31));

    assertThat(statusOf(order)).isEqualTo("RELEASED");
    assertThat(usesOf(id)).isZero();
    assertThat(statusOf(saved)).as("the use of a saved order stays").isEqualTo("USED");
    assertThat(usesOf(otherId)).isEqualTo(1);
    assertThat(promotion.check(new UserId(UUID.randomUUID()), code, null).outcome()).isEqualTo(CouponOutcome.APPLIES);
  }

  /**
   * The sweeper picks the held uses past their hold, and then gives back each one. An order saved in between has used
   * its use by then, and keeps it.
   */
  @Test
  void aUseUsedAfterTheSweeperPickedItIsKept() {
    String code = newCode();
    String id = add(admin, code, with(fixed(50_000), "totalLimit", 1));
    OrderId order = new OrderId(UUID.randomUUID());
    promotion.redeem(redeem(order, code, 50_000));
    Instant later = Instant.now().plus(Duration.ofMinutes(31));
    assertThat(redemptions.heldPast(later, 1_000)).contains(order.value());

    promotion.use(order);

    assertThat(redemptions.expire(order.value(), later)).isFalse();
    assertThat(statusOf(order)).isEqualTo("USED");
    assertThat(usesOf(id)).isEqualTo(1);
  }

  // The second door: what the database refuses, whatever the program does.

  @Test
  void theDatabaseNeverCountsMoreUsesThanTheTotalLimit() {
    String id = add(admin, newCode(), with(fixed(10_000), "totalLimit", 1));
    insertUse(id, UUID.randomUUID());

    assertThatThrownBy(() -> insertUse(id, UUID.randomUUID()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("coupons_uses_within_limit");
    assertThat(usesOf(id)).isEqualTo(1);
    assertThat(redemptionsOf(id)).isEqualTo(1);
  }

  @Test
  void theDatabaseNeverGivesAShopperMoreUsesThanTheirLimit() {
    String id = add(admin, newCode(), fixed(10_000));
    UUID somebody = UUID.randomUUID();
    insertUse(id, somebody);

    assertThatThrownBy(() -> insertUse(id, somebody))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("coupon_redemptions_per_shopper");
    assertThat(usesOf(id)).isEqualTo(1);
  }

  @Test
  void aUseMovesOneWayAndIsBornHeld() {
    String id = add(admin, newCode(), fixed(10_000));
    UUID order = insertUse(id, UUID.randomUUID());
    database.update("UPDATE promotion.coupon_redemptions SET status = 'USED' WHERE order_id = ?", order);

    assertThatThrownBy(
            () -> database.update("UPDATE promotion.coupon_redemptions SET status = 'HELD' WHERE order_id = ?", order))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("coupon_redemptions_one_way");
    database.update(
        "UPDATE promotion.coupon_redemptions SET status = 'RELEASED', released_at = now() WHERE order_id = ?", order);
    assertThat(usesOf(id)).isZero();
    for (String back : List.of("HELD", "USED")) {
      assertThatThrownBy(
              () ->
                  database.update(
                      "UPDATE promotion.coupon_redemptions SET status = ?, released_at = NULL WHERE order_id = ?",
                      back,
                      order))
          .isInstanceOf(DataAccessException.class);
    }
    assertThatThrownBy(() -> database.update("DELETE FROM promotion.coupon_redemptions WHERE order_id = ?", order))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE promotion.coupon_redemptions SET discount_paise = 0 WHERE order_id = ?", order))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(usesOf(id)).isZero();
  }

  // Helpers.

  private RedeemCoupon redeem(OrderId order, String code, long discount) {
    return new RedeemCoupon(order, shopper, code, GOODS, new Money(discount));
  }

  /** A use as placement holds it, written straight into the table. Returns its order. */
  private UUID insertUse(String coupon, UUID user) {
    UUID order = UUID.randomUUID();
    database.update(
        """
        INSERT INTO promotion.coupon_redemptions (order_id, coupon_id, user_id, discount_paise, redeemed_at, held_until)
        VALUES (?, ?::uuid, ?, 10000, now(), now() + interval '30 minutes')
        """,
        order,
        coupon,
        user);
    return order;
  }

  private int usesOf(String coupon) {
    return read(admin, coupon).required("uses").asInt();
  }

  private int redemptionsOf(String coupon) {
    return database.queryForObject(
        "SELECT count(*)::int FROM promotion.coupon_redemptions WHERE coupon_id = ?::uuid", Integer.class, coupon);
  }

  private int rowsOf(OrderId order) {
    return database.queryForObject(
        "SELECT count(*)::int FROM promotion.coupon_redemptions WHERE order_id = ?", Integer.class, order.value());
  }

  private String statusOf(OrderId order) {
    return database.queryForObject(
        "SELECT status FROM promotion.coupon_redemptions WHERE order_id = ?", String.class, order.value());
  }
}
