package com.polluxkart.cart.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.cart.api.PutLine;
import com.polluxkart.cart.api.PutLine.Outcome;
import com.polluxkart.cart.api.WantedLine;
import com.polluxkart.cart.internal.PutInRule.Decision;
import com.polluxkart.cart.internal.PutInRule.Held;
import com.polluxkart.cart.internal.PutInRule.Write;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * The rule of "Buy again" in the cart, line by line. The ids are those of the test plan,
 * docs/design/test/issue-356-buy-again.md.
 */
class PutInRuleTest {

  private static final SkuId BLACK = new SkuId(UUID.randomUUID());
  private static final SkuId BLUE = new SkuId(UUID.randomUUID());
  private static final SkuId COVER = new SkuId(UUID.randomUUID());
  private static final SkuId GONE = new SkuId(UUID.randomUUID());

  private static final Money PHONE = new Money(29_999_00L);
  private static final Money DEARER = new Money(31_999_00L);
  private static final Money CASE = new Money(499_00L);

  @Test
  void r1_linesOnSaleWithStockGoIntoAnEmptyCartAsTheyAreAsked() {
    var wanted = List.of(line(BLACK, 2, PHONE), line(BLUE, 1, DEARER), line(COVER, 3, CASE));

    var decisions = PutInRule.decide(wanted, Set.of(BLACK, BLUE, COVER), stock(20, 20, 20), Map.of(), 0);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(BLACK, Outcome.PUT_IN, false),
            new PutLine(BLUE, Outcome.PUT_IN, false),
            new PutLine(COVER, Outcome.PUT_IN, false));
    assertThat(writes(decisions))
        .containsExactly(
            new Write(BLACK, 2, 29_999_00L, true),
            new Write(BLUE, 1, 31_999_00L, true),
            new Write(COVER, 3, 499_00L, true));
  }

  @Test
  void r2_aVersionThatIsNotOnSaleOrThatCatalogDoesNotKnowIsNotOnSale() {
    var wanted = List.of(line(BLUE, 1, DEARER), line(GONE, 1, PHONE), line(BLACK, 1, PHONE));

    // Blue is known and counted, but not on sale; nobody knows the gone one.
    var decisions =
        PutInRule.decide(wanted, Set.of(BLACK), Map.of(BLUE, 5, GONE, 5, BLACK, 5), Map.of(), 0);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(BLUE, Outcome.NOT_ON_SALE, false),
            new PutLine(GONE, Outcome.NOT_ON_SALE, false),
            new PutLine(BLACK, Outcome.PUT_IN, false));
    assertThat(writes(decisions)).extracting(Write::sku).containsExactly(BLACK);
  }

  @Test
  void r3_aVersionWithNothingToBuyIsOutOfStockAlsoWhenTheCartHoldsIt() {
    var wanted = List.of(line(BLACK, 1, PHONE), line(BLUE, 2, DEARER), line(COVER, 1, CASE));

    var decisions =
        PutInRule.decide(
            wanted,
            Set.of(BLACK, BLUE, COVER),
            Map.of(BLACK, 0, COVER, 1),
            Map.of(BLUE, new Held(1, 31_999_00L)),
            1);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(BLACK, Outcome.OUT_OF_STOCK, false),
            new PutLine(BLUE, Outcome.OUT_OF_STOCK, false),
            new PutLine(COVER, Outcome.PUT_IN, false));
    assertThat(writes(decisions)).extracting(Write::sku).containsExactly(COVER);
  }

  @Test
  void r4_aLineThatTheCartHoldsWithAsManyOrMoreStaysAsItIs() {
    var wanted = List.of(line(COVER, 2, CASE), line(BLACK, 2, PHONE));
    var held = Map.of(COVER, new Held(5, 499_00L), BLACK, new Held(2, 29_999_00L));

    var decisions = PutInRule.decide(wanted, Set.of(BLACK, COVER), stock(20, 20, 20), held, 2);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(COVER, Outcome.ALREADY_IN_CART, false),
            new PutLine(BLACK, Outcome.ALREADY_IN_CART, false));
    assertThat(writes(decisions)).isEmpty();
  }

  @Test
  void r5_aLineThatTheCartHoldsWithFewerIsRaisedAtTheLowerOfTheTwoPricesSeen() {
    var wanted = List.of(line(BLACK, 2, PHONE), line(BLUE, 2, DEARER), line(COVER, 3, CASE));
    var held =
        Map.of(
            // Chosen dearer than the order's price, chosen cheaper, and from before the cart knew a price seen.
            BLACK, new Held(1, 31_999_00L),
            BLUE, new Held(1, 29_999_00L),
            COVER, new Held(1, null));

    var decisions = PutInRule.decide(wanted, Set.of(BLACK, BLUE, COVER), stock(20, 20, 20), held, 3);

    assertThat(lines(decisions)).extracting(PutLine::outcome).containsOnly(Outcome.PUT_IN);
    assertThat(writes(decisions))
        .containsExactly(
            new Write(BLACK, 2, 29_999_00L, false),
            new Write(BLUE, 2, 29_999_00L, false),
            new Write(COVER, 3, 499_00L, false));
  }

  @Test
  void r6_aFullCartTakesNoNewLineButStillSaysWhatItHolds() {
    SkuId fourth = new SkuId(UUID.randomUUID());
    var wanted =
        List.of(line(BLACK, 1, PHONE), line(BLUE, 1, DEARER), line(COVER, 1, CASE), line(fourth, 1, CASE));
    var held = Map.of(COVER, new Held(1, 499_00L));
    var onSale = Set.of(BLACK, BLUE, COVER, fourth);
    var available = new HashMap<>(stock(20, 20, 20));
    available.put(fourth, 20);

    var decisions = PutInRule.decide(wanted, onSale, available, held, Carts.MOST_LINES - 1);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(BLACK, Outcome.PUT_IN, false),
            new PutLine(BLUE, Outcome.CART_FULL, false),
            new PutLine(COVER, Outcome.ALREADY_IN_CART, false),
            new PutLine(fourth, Outcome.CART_FULL, false));
    assertThat(writes(decisions)).extracting(Write::sku).containsExactly(BLACK);
  }

  @Test
  void r6_aCartOfFiftyLinesTakesNoneAndOneBelowTakesOne() {
    var wanted = List.of(line(BLACK, 1, PHONE));

    assertThat(lines(PutInRule.decide(wanted, Set.of(BLACK), stock(5, 5, 5), Map.of(), Carts.MOST_LINES)))
        .containsExactly(new PutLine(BLACK, Outcome.CART_FULL, false));
    assertThat(lines(PutInRule.decide(wanted, Set.of(BLACK), stock(5, 5, 5), Map.of(), Carts.MOST_LINES - 1)))
        .containsExactly(new PutLine(BLACK, Outcome.PUT_IN, false));
  }

  @Test
  void r7_fewerInStockComparesTheUnitsWithWhatTheCartThenHolds() {
    var wanted = List.of(line(BLACK, 3, PHONE), line(BLUE, 3, DEARER), line(COVER, 1, CASE));
    var held = Map.of(COVER, new Held(3, 499_00L));

    var decisions = PutInRule.decide(wanted, Set.of(BLACK, BLUE, COVER), stock(3, 2, 2), held, 1);

    assertThat(lines(decisions))
        .containsExactly(
            new PutLine(BLACK, Outcome.PUT_IN, false),
            new PutLine(BLUE, Outcome.PUT_IN, true),
            new PutLine(COVER, Outcome.ALREADY_IN_CART, true));
    // Fewer in stock still goes in at the quantity asked: the cart never tells the number of units.
    assertThat(writes(decisions)).extracting(Write::quantity).containsExactly(3, 3);
  }

  @Test
  void r7_aRaisedLineComparesTheUnitsWithItsNewQuantity() {
    var wanted = List.of(line(BLACK, 3, PHONE));

    var decisions =
        PutInRule.decide(wanted, Set.of(BLACK), stock(2, 0, 0), Map.of(BLACK, new Held(1, 29_999_00L)), 1);

    assertThat(lines(decisions)).containsExactly(new PutLine(BLACK, Outcome.PUT_IN, true));
  }

  @Test
  void r8_linesThatNoCartCanHoldAreRefusedBeforeAnythingIsDecided() {
    assertThatThrownBy(() -> PutInRule.check(List.of(line(BLACK, Carts.MOST_OF_ONE + 1, PHONE))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PutInRule.check(List.of(line(BLACK, 0, PHONE))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PutInRule.check(List.of(line(BLACK, 1, PHONE), line(BLACK, 2, PHONE))))
        .isInstanceOf(IllegalArgumentException.class);
    var many =
        IntStream.rangeClosed(1, Carts.MOST_LINES + 1)
            .mapToObj(i -> line(new SkuId(UUID.randomUUID()), 1, CASE))
            .toList();
    assertThatThrownBy(() -> PutInRule.check(many)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PutInRule.decide(many, new HashSet<>(), Map.of(), Map.of(), 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void r8_theLimitsThemselvesAreAllowed() {
    var fifty =
        IntStream.rangeClosed(1, Carts.MOST_LINES)
            .mapToObj(i -> line(new SkuId(UUID.randomUUID()), Carts.MOST_OF_ONE, CASE))
            .toList();
    var onSale = new HashSet<SkuId>();
    var available = new HashMap<SkuId, Integer>();
    fifty.forEach(
        line -> {
          onSale.add(line.sku());
          available.put(line.sku(), 50);
        });

    var decisions = PutInRule.decide(fifty, onSale, available, Map.of(), 0);

    assertThat(lines(decisions)).extracting(PutLine::outcome).containsOnly(Outcome.PUT_IN).hasSize(50);
    assertThat(writes(decisions)).extracting(Write::quantity).containsOnly(Carts.MOST_OF_ONE);
  }

  private static WantedLine line(SkuId sku, int quantity, Money priceSeen) {
    return new WantedLine(sku, quantity, priceSeen);
  }

  private static Map<SkuId, Integer> stock(int black, int blue, int cover) {
    return Map.of(BLACK, black, BLUE, blue, COVER, cover);
  }

  private static List<PutLine> lines(List<Decision> decisions) {
    return decisions.stream().map(Decision::line).toList();
  }

  private static List<Write> writes(List<Decision> decisions) {
    var writes = new ArrayList<Write>();
    decisions.forEach(
        decision -> {
          if (decision.write() != null) {
            writes.add(decision.write());
          }
        });
    return writes;
  }
}
