package com.polluxkart.cart.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.cart.api.CartLine;
import com.polluxkart.cart.api.PutLine;
import com.polluxkart.cart.api.WantedLine;
import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The lines of an account's cart for other services, read as the page of the cart reads them. */
@Service
class CartForOthers implements CartApi {

  private final CartBook book;
  private final CatalogApi catalog;
  private final InventoryApi inventory;
  private final TransactionTemplate transaction;
  private final Clock clock;

  CartForOthers(
      CartBook book,
      CatalogApi catalog,
      InventoryApi inventory,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.book = book;
    this.catalog = catalog;
    this.inventory = inventory;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  @Override
  public List<CartLine> linesOf(UserId account) {
    return book.ofAccount(account.value()).lines().stream()
        .map(line -> new CartLine(new SkuId(line.sku()), line.quantity()))
        .toList();
  }

  @Override
  public void takeOut(UserId account, List<SkuId> skus) {
    // Under the cart's lock, as every change of a cart, so that it cannot meet another change of the same cart.
    transaction.executeWithoutResult(
        status ->
            book.holdOfAccount(account.value())
                .ifPresent(
                    cart -> {
                      boolean changed = false;
                      for (SkuId sku : skus) {
                        changed |= book.removeLine(cart, sku.value());
                      }
                      if (changed) {
                        book.touch(cart, clock.instant());
                      }
                    }));
  }

  @Override
  public List<PutLine> putIn(UserId account, List<WantedLine> lines) {
    PutInRule.check(lines);
    if (lines.isEmpty()) {
      return List.of();
    }
    List<SkuId> skus = lines.stream().map(WantedLine::sku).toList();
    // One question to each, before the cart is held, as every change of a cart asks them: no transaction is open.
    Set<SkuId> onSale =
        catalog.versions(skus).stream()
            .filter(CatalogVersion::onSale)
            .map(CatalogVersion::sku)
            .collect(Collectors.toSet());
    List<SkuId> toCount = skus.stream().filter(onSale::contains).toList();
    Map<SkuId, Integer> available =
        toCount.isEmpty()
            ? Map.of()
            : inventory.available(toCount).stream().collect(Collectors.toMap(Available::sku, Available::units));
    // What the cart holds only turns a line that could go in into one that is there already, or past a full cart.
    List<PutInRule.Decision> anyCart = PutInRule.decide(lines, onSale, available, Map.of(), 0);
    if (anyCart.stream().allMatch(decision -> decision.write() == null)) {
      // Nothing can go in, so no cart is held, or made.
      return outcomes(anyCart);
    }
    return Objects.requireNonNull(
        transaction.execute(
            status -> {
              // The database keeps microseconds, so each new line can stand a microsecond before the one above it.
              Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
              UUID cart = book.holdOrMakeOfAccount(account.value(), now);
              CartBook.Contents contents = book.ofAccount(account.value());
              Map<SkuId, PutInRule.Held> held =
                  contents.lines().stream()
                      .collect(
                          Collectors.toMap(
                              line -> new SkuId(line.sku()),
                              line -> new PutInRule.Held(line.quantity(), line.priceSeenPaise())));
              List<PutInRule.Decision> decisions =
                  PutInRule.decide(lines, onSale, available, held, contents.lines().size());
              boolean changed = false;
              for (int i = 0; i < decisions.size(); i++) {
                PutInRule.Write write = decisions.get(i).write();
                if (write == null) {
                  continue;
                }
                UUID sku = write.sku().value();
                if (write.isNew()) {
                  // The cart shows the newest first, so the first line asked stands at the top.
                  book.addLine(cart, sku, write.quantity(), write.priceSeenPaise(), now.minus(i, ChronoUnit.MICROS));
                } else {
                  book.setQuantity(cart, sku, write.quantity());
                  book.seePrice(cart, sku, write.priceSeenPaise());
                }
                changed = true;
              }
              if (changed) {
                book.touch(cart, now);
              }
              return outcomes(decisions);
            }));
  }

  private static List<PutLine> outcomes(List<PutInRule.Decision> decisions) {
    return decisions.stream().map(PutInRule.Decision::line).toList();
  }
}
