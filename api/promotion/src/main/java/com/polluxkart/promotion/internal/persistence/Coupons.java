package com.polluxkart.promotion.internal.persistence;

import com.polluxkart.promotion.internal.Coupon;
import com.polluxkart.promotion.internal.CouponDraft;
import com.polluxkart.promotion.internal.CouponStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The shop may read, add and change coupons, but never their count of uses, which only the uses themselves change,
 * and it deletes none.
 */
@Repository
public class Coupons {

  private static final String COLUMNS =
      """
      id, version, code, kind, percent, amount_paise, minimum_order_paise, maximum_discount_paise, starts_at, ends_at,
      total_limit, per_shopper_limit, uses, status, created_at""";

  private final JdbcClient database;

  Coupons(JdbcClient database) {
    this.database = database;
  }

  /** The newest first. A shop has tens of coupons, not thousands. */
  public List<Coupon> all() {
    return database
        .sql("SELECT " + COLUMNS + " FROM promotion.coupons ORDER BY created_at DESC, id DESC")
        .query(Coupon.class)
        .list();
  }

  public Optional<Coupon> find(UUID id) {
    return database
        .sql("SELECT " + COLUMNS + " FROM promotion.coupons WHERE id = :id")
        .param("id", id)
        .query(Coupon.class)
        .optional();
  }

  /** The row stays as it is until the end of the transaction, so a decision about it stays true. */
  public Optional<Coupon> findAndHold(UUID id) {
    return database
        .sql("SELECT " + COLUMNS + " FROM promotion.coupons WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(Coupon.class)
        .optional();
  }

  /** @param code in capitals, as the shop keeps it */
  public Optional<Coupon> withCode(String code) {
    return database
        .sql("SELECT " + COLUMNS + " FROM promotion.coupons WHERE code = :code")
        .param("code", code)
        .query(Coupon.class)
        .optional();
  }

  /**
   * Holds the coupon's row until the end of the transaction: every other use of it waits, so its count of uses and
   * each shopper's uses stay as they are read until this one is written.
   */
  public Optional<Coupon> withCodeAndHold(String code) {
    return database
        .sql("SELECT " + COLUMNS + " FROM promotion.coupons WHERE code = :code FOR UPDATE")
        .param("code", code)
        .query(Coupon.class)
        .optional();
  }

  /** Returns nothing when another coupon has the code. */
  public Optional<UUID> add(String code, CouponDraft draft, Instant now) {
    return database
        .sql(
            """
            INSERT INTO promotion.coupons
                   (code, kind, percent, amount_paise, minimum_order_paise, maximum_discount_paise, starts_at, ends_at,
                    total_limit, per_shopper_limit, created_at)
            VALUES (:code, :kind, :percent, :amount, :minimum, :maximum, :starts, :ends, :total, :perShopper, :now)
            ON CONFLICT (code) DO NOTHING
            RETURNING id
            """)
        .param("code", code)
        .params(paramsOf(draft))
        .param("now", Timestamp.from(now))
        .query(UUID.class)
        .optional();
  }

  /** Counts up the version. The status and the uses stay. Hold the row first. */
  public void change(UUID id, CouponDraft draft) {
    int changed =
        database
            .sql(
                """
                UPDATE promotion.coupons
                   SET kind = :kind, percent = :percent, amount_paise = :amount, minimum_order_paise = :minimum,
                       maximum_discount_paise = :maximum, starts_at = :starts, ends_at = :ends, total_limit = :total,
                       per_shopper_limit = :perShopper, version = version + 1
                 WHERE id = :id
                """)
            .params(paramsOf(draft))
            .param("id", id)
            .update();
    if (changed != 1) {
      throw new IllegalStateException("a coupon is never deleted, and its row is held");
    }
  }

  /** The version stays: see {@code CouponAdmin.changeStatus}. */
  public void changeStatus(UUID id, CouponStatus status) {
    database
        .sql("UPDATE promotion.coupons SET status = :status WHERE id = :id")
        .param("status", status.name())
        .param("id", id)
        .update();
  }

  private static Map<String, @Nullable Object> paramsOf(CouponDraft draft) {
    var params = new HashMap<String, @Nullable Object>();
    params.put("kind", draft.kind().name());
    params.put("percent", draft.percent());
    params.put("amount", draft.amountPaise());
    params.put("minimum", draft.minimumOrderPaise());
    params.put("maximum", draft.maximumDiscountPaise());
    params.put("starts", Timestamp.from(draft.startsAt()));
    Instant ends = draft.endsAt();
    params.put("ends", ends == null ? null : Timestamp.from(ends));
    params.put("total", draft.totalLimit());
    params.put("perShopper", draft.perShopperLimit());
    return params;
  }
}
