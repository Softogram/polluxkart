package com.polluxkart.inventory.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A request to hold units of one or more versions for an order, all or nothing.
 *
 * @param idempotencyKey made by the caller for this one attempt. The same request sent again with it holds
 *     nothing a second time, and gets the first answer
 * @param order the order the units are for. An order holds stock with one reservation at a time
 * @param lines each version once
 * @param holdMinutes how long the reservation stays active before the sweeper may give the units back, if
 *     nobody commits or releases it first
 */
public record ReserveStock(UUID idempotencyKey, OrderId order, List<Line> lines, int holdMinutes) {

  public static final int MOST_LINES = 100;
  public static final int LONGEST_HOLD_MINUTES = 60;

  public ReserveStock {
    Objects.requireNonNull(idempotencyKey, "idempotencyKey");
    Objects.requireNonNull(order, "order");
    lines = List.copyOf(lines);
    if (lines.isEmpty() || lines.size() > MOST_LINES) {
      throw new IllegalArgumentException("a reservation has 1 to " + MOST_LINES + " lines");
    }
    var versions = new HashSet<SkuId>();
    for (Line line : lines) {
      if (!versions.add(line.sku())) {
        throw new IllegalArgumentException("each version once, and " + line.sku() + " came twice");
      }
    }
    if (holdMinutes < 1 || holdMinutes > LONGEST_HOLD_MINUTES) {
      throw new IllegalArgumentException("a hold is 1 to " + LONGEST_HOLD_MINUTES + " minutes");
    }
  }

  /** Units of one version. */
  public record Line(SkuId sku, int quantity) {

    public static final int MOST_UNITS = 10_000;

    public Line {
      Objects.requireNonNull(sku, "sku");
      if (quantity < 1 || quantity > MOST_UNITS) {
        throw new IllegalArgumentException("a line holds 1 to " + MOST_UNITS + " units");
      }
    }
  }
}
