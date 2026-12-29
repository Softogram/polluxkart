package com.polluxkart.order.internal;

import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an admin found when the units of an order came back to the shop, in a parcel that the courier brought back
 * undelivered (#152) or from a shopper whose return the shop accepts (#401): for each line of the order, how many units
 * passed the check and go back on sale, and why any were written off. The designs:
 * docs/design/low-level/issue-152-returned-to-origin.md and docs/design/low-level/issue-401-accept-returns.md.
 *
 * @param lines one for each line of the order, in the order of the lines
 * @param note why units were written off, the note of the move to RTO or to RETURNED. Null for none, which is allowed
 *     only when no unit was written off
 */
public record UnitsCheck(List<Line> lines, @Nullable String note) {

  public UnitsCheck {
    lines = List.copyOf(lines);
    if (lines.isEmpty()) {
      throw new IllegalArgumentException("an order has at least one line");
    }
  }

  /**
   * One line of the order, and what came back of it.
   *
   * @param position the line's own, from 1
   * @param quantity how many units it sold
   * @param unitsBack how many of them passed the check, from 0 to {@code quantity}
   */
  public record Line(int position, SkuId sku, int quantity, int unitsBack) {

    public Line {
      Objects.requireNonNull(sku, "sku");
      if (unitsBack < 0 || unitsBack > quantity) {
        throw new IllegalArgumentException(
            "line " + position + " sold " + quantity + " units, and " + unitsBack + " cannot come back");
      }
    }

    /** How many units failed the check, and never go back on sale. */
    public int writtenOff() {
      return quantity - unitsBack;
    }
  }

  /** A line of an order as it was sold, before anything came back of it. */
  public record Sold(int position, SkuId sku, int quantity) {}

  /**
   * The check that an admin's request asks for, of an order with these lines.
   *
   * @param unitsBack the numbers of the request, one for each line in the order of the lines
   * @param note as the admin typed it. Spaces at its ends are dropped, and a note of spaces is none, as {@link Move}
   *     keeps it
   * @throws ServiceException {@code units_back_invalid} when there is not one number for each line, or one is below 0
   *     or above its line's quantity; {@code write_off_note_needed} when a unit is written off and no note says why
   */
  public static UnitsCheck of(List<Sold> sold, List<@Nullable Integer> unitsBack, @Nullable String note) {
    if (unitsBack.size() != sold.size()) {
      throw new ServiceException(
          OrderErrorCode.UNITS_BACK_INVALID,
          "the order has " + sold.size() + " lines, and the request gives " + unitsBack.size() + " numbers");
    }
    List<Line> lines = new ArrayList<>();
    for (int i = 0; i < sold.size(); i++) {
      Sold line = sold.get(i);
      Integer back = unitsBack.get(i);
      if (back == null || back < 0 || back > line.quantity()) {
        throw new ServiceException(
            OrderErrorCode.UNITS_BACK_INVALID,
            "line " + line.position() + " sold " + line.quantity() + " units, and " + back + " cannot come back");
      }
      lines.add(new Line(line.position(), line.sku(), line.quantity(), back));
    }
    String kept = note == null || note.isBlank() ? null : note.strip();
    UnitsCheck check = new UnitsCheck(lines, kept);
    if (check.writesOff() && kept == null) {
      throw new ServiceException(OrderErrorCode.WRITE_OFF_NOTE_NEEDED, "a unit is written off, and no note says why");
    }
    return check;
  }

  /** Whether any unit failed the check. */
  public boolean writesOff() {
    return lines.stream().anyMatch(line -> line.writtenOff() > 0);
  }

  /** The same units back of each line, whatever the note: what a repeat of the request must ask again. */
  public boolean sameUnitsAs(List<Line> found) {
    return lines.equals(found);
  }
}
