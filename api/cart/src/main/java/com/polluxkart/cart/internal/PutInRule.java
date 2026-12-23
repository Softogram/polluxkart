package com.polluxkart.cart.internal;

import com.polluxkart.cart.api.PutLine;
import com.polluxkart.cart.api.PutLine.Outcome;
import com.polluxkart.cart.api.WantedLine;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Which of the lines that another service asks for go into a cart, and how (#356, "Buy again"). It asks nothing and
 * writes nothing, so that every case is a unit test; the cart is held while it decides.
 *
 * <p>A line goes in when it is on sale and at least one unit of it can be bought now, in the quantity asked. A line
 * that the cart holds already keeps the larger of the two quantities, never their sum, and the lower of the two prices
 * seen, as the merge of a guest cart does (#126). So the same lines asked twice change nothing the second time.
 */
final class PutInRule {

  /**
   * A line that the cart holds now.
   *
   * @param priceSeenPaise null for a line from before #127
   */
  record Held(int quantity, @Nullable Long priceSeenPaise) {}

  /**
   * What to write for a line that goes in.
   *
   * @param isNew a new line of the cart, or else one that the cart holds with fewer
   */
  record Write(SkuId sku, int quantity, long priceSeenPaise, boolean isNew) {}

  /** What becomes of one line, and what to write for it: nothing, unless it goes in. */
  record Decision(PutLine line, @Nullable Write write) {}

  private PutInRule() {}

  /**
   * Refuses what no order and no cart can hold, before anything is asked.
   *
   * @throws IllegalArgumentException for a quantity outside 1 to {@link Carts#MOST_OF_ONE}, a version asked twice, or
   *     more than {@link Carts#MOST_LINES} lines
   */
  static void check(List<WantedLine> wanted) {
    if (wanted.size() > Carts.MOST_LINES) {
      throw new IllegalArgumentException("a cart holds at most " + Carts.MOST_LINES + " lines, not " + wanted.size());
    }
    Set<SkuId> seen = new HashSet<>();
    for (WantedLine line : wanted) {
      if (line.quantity() < 1 || line.quantity() > Carts.MOST_OF_ONE) {
        throw new IllegalArgumentException("a line holds 1 to " + Carts.MOST_OF_ONE + ", not " + line.quantity());
      }
      if (!seen.add(line.sku())) {
        throw new IllegalArgumentException(line.sku() + " is asked twice");
      }
    }
  }

  /**
   * One decision for each line, in the order asked.
   *
   * @param onSale the versions that are on sale now. Any other, also one that catalog does not know, is not
   * @param available the units that can be bought now of each version on sale. A version without a number has none
   * @param held the lines that the cart holds now, by their version
   * @param lines how many different versions the cart holds now
   */
  static List<Decision> decide(
      List<WantedLine> wanted,
      Set<SkuId> onSale,
      Map<SkuId, Integer> available,
      Map<SkuId, Held> held,
      int lines) {
    check(wanted);
    var decisions = new ArrayList<Decision>(wanted.size());
    int inCart = lines;
    for (WantedLine line : wanted) {
      SkuId sku = line.sku();
      if (!onSale.contains(sku)) {
        decisions.add(nothing(sku, Outcome.NOT_ON_SALE, false));
        continue;
      }
      int units = available.getOrDefault(sku, 0);
      if (units < 1) {
        decisions.add(nothing(sku, Outcome.OUT_OF_STOCK, false));
        continue;
      }
      Held there = held.get(sku);
      if (there != null) {
        if (there.quantity() >= line.quantity()) {
          decisions.add(nothing(sku, Outcome.ALREADY_IN_CART, units < there.quantity()));
          continue;
        }
        long seen =
            there.priceSeenPaise() == null
                ? line.priceSeen().paise()
                : Math.min(there.priceSeenPaise(), line.priceSeen().paise());
        decisions.add(putIn(sku, units < line.quantity(), new Write(sku, line.quantity(), seen, false)));
        continue;
      }
      if (inCart >= Carts.MOST_LINES) {
        decisions.add(nothing(sku, Outcome.CART_FULL, false));
        continue;
      }
      inCart++;
      decisions.add(
          putIn(sku, units < line.quantity(), new Write(sku, line.quantity(), line.priceSeen().paise(), true)));
    }
    return List.copyOf(decisions);
  }

  private static Decision nothing(SkuId sku, Outcome outcome, boolean fewerInStock) {
    return new Decision(new PutLine(sku, outcome, fewerInStock), null);
  }

  private static Decision putIn(SkuId sku, boolean fewerInStock, Write write) {
    return new Decision(new PutLine(sku, Outcome.PUT_IN, fewerInStock), write);
  }
}
