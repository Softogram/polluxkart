package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The return window of an order (#151), as a request for a return, the admin's page and the shopper's page all read
 * it: from the day of delivery that the admin gave with the order's own move from SHIPPED to DELIVERED (#455), with the
 * shop's setting, by the shop's clock. So each says what the request decides. It reads only.
 */
@Service
public class ReturnWindows {

  private final ReturnRequests requests;
  private final ReturnSettings settings;
  private final Clock clock;

  ReturnWindows(ReturnRequests requests, ReturnSettings settings, Clock clock) {
    this.requests = requests;
    this.settings = settings;
    this.clock = clock;
  }

  /** The window of an order, with one query. Nothing for an order that was never delivered. */
  public Optional<ReturnWindow> of(OrderId order) {
    return requests.deliveredOn(order).map(settings::windowOf);
  }

  /** The moment of the shop's clock, which a window is open or closed at. */
  Instant now() {
    return clock.instant();
  }

  /**
   * The last day on which the shopper may ask to return their delivered order, while they still may: null for an
   * order at any other status and after the window, without a query unless it is delivered.
   */
  public @Nullable LocalDate lastDayOpenNow(ShownOrder order) {
    if (order.status() != OrderStatus.DELIVERED) {
      return null;
    }
    return of(order.id()).filter(window -> window.isOpenAt(now())).map(ReturnWindow::lastDay).orElse(null);
  }

  /**
   * Where an order at its shopper stands with its return, for admins: its window, whether a return may be asked for
   * now, and the request that it waits for, with one query more for that. Null for an order that was never delivered,
   * without a query when its status says so.
   */
  AdminOrder.@Nullable Returns stateOf(ShownOrder order) {
    if (!CashCollection.AT_ITS_SHOPPER.contains(order.status())) {
      return null;
    }
    Optional<ReturnWindow> window = of(order.id());
    if (window.isEmpty()) {
      return null;
    }
    ReturnAsked asked =
        order.status() == OrderStatus.RETURN_REQUESTED ? requests.waitingOf(order.id()).orElse(null) : null;
    return new AdminOrder.Returns(window.get(), window.get().isOpenAt(now()), asked);
  }
}
