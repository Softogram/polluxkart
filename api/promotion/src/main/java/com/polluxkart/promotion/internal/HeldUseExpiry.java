package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.internal.persistence.Redemptions;
import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The sweeper of coupons: gives back the uses that are still held after their hold, because the program died before
 * their order was saved, or the order service never said what became of it. A saved order's use is used within a
 * moment, and a failed one's is given back at once, so this finds only what a crash left.
 */
@Component
class HeldUseExpiry implements Job {

  /** Uses looked at in one go. A run goes on until it finds fewer. */
  static final int PAGE = 100;

  private static final Logger LOG = LoggerFactory.getLogger(HeldUseExpiry.class);

  private final Redemptions redemptions;
  private final Clock clock;

  HeldUseExpiry(Redemptions redemptions, Clock clock) {
    this.redemptions = redemptions;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "coupon_hold_expiry";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    Instant now = clock.instant();
    int released = 0;
    List<UUID> page;
    do {
      page = redemptions.heldPast(now, PAGE);
      int inPage = 0;
      for (UUID order : page) {
        if (redemptions.expire(order, now)) {
          inPage++;
        }
      }
      released += inPage;
      // Others moved every one of this page in between. Leave the rest to the next run, so that a run can never go
      // round for ever.
      if (inPage == 0) {
        break;
      }
    } while (page.size() == PAGE);
    if (released > 0) {
      LOG.atWarn()
          .addKeyValue("event", "coupon_uses_expired")
          .addKeyValue("count", released)
          .log("gave back the uses of coupons whose orders never came");
    }
    return released;
  }
}
