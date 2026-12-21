package com.polluxkart.cart.internal;

import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The carts of guests: which versions and how many, never a price. Catalog and inventory are asked before a
 * transaction opens, and every change of one cart holds its row, so two presses at the same moment add up.
 */
@Service
public class Carts {

  /** The most of one version in a cart (delegated choice, 2026-12-21). */
  public static final int MOST_OF_ONE = 10;

  /** The most different versions in a cart. Catalog answers for all of them in one question. */
  public static final int MOST_LINES = 50;

  /** A guest cart is kept this long after its last change, and its cookie lasts as long. */
  public static final Duration KEPT = Duration.ofDays(30);

  /** So that one computer cannot fill the database with empty carts. A browser with a cart is never counted. */
  static final Limit NEW_CARTS = new Limit("new_cart_per_connection", 100, Duration.ofHours(1));

  private final CartBook book;
  private final CatalogApi catalog;
  private final InventoryApi inventory;
  private final RateLimiter limiter;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Carts(
      CartBook book,
      CatalogApi catalog,
      InventoryApi inventory,
      RateLimiter limiter,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.book = book;
    this.catalog = catalog;
    this.inventory = inventory;
    this.limiter = limiter;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /** What a change gives back: the cart, and the token whose cookie lasts 30 days more, or none. */
  public record Changed(ShownCart cart, @Nullable CartToken token) {}

  /** The cart of this token, or an empty one. It writes nothing. */
  public ShownCart read(@Nullable CartToken token) {
    return token == null ? ShownCart.EMPTY : shown(book.linesOf(token.hash(), oldest()));
  }

  /**
   * Adds units of a version, or raises the quantity of its line. Without a cart of its own, the browser gets a new
   * cart with a new token.
   *
   * @param quantity 1 to {@link #MOST_OF_ONE}
   */
  public Changed add(@Nullable CartToken token, SkuId sku, int quantity) {
    CatalogVersion version =
        catalog.versions(List.of(sku)).stream()
            .filter(CatalogVersion::onSale)
            .findFirst()
            .orElseThrow(() -> new ServiceException(CartErrorCode.NOT_ON_SALE, sku + " is not on sale"));
    if (inventory.available(List.of(version.sku())).getFirst().units() < 1) {
      throw new ServiceException(CartErrorCode.OUT_OF_STOCK, sku + " is out of stock");
    }
    CartToken used =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
                  Instant now = clock.instant();
                  var held = token == null ? null : book.hold(token.hash(), oldest()).orElse(null);
                  CartToken kept = held == null ? CartToken.create() : token;
                  UUID cart = held == null ? newCart(kept, now) : held;
                  addTo(cart, sku.value(), quantity, now);
                  book.touch(cart, now);
                  return kept;
                }));
    return new Changed(read(used), used);
  }

  /**
   * Sets how many of a version the cart holds.
   *
   * @param quantity 1 to {@link #MOST_OF_ONE}
   */
  public Changed change(@Nullable CartToken token, SkuId sku, int quantity) {
    transaction.executeWithoutResult(
        status -> {
          UUID cart = token == null ? null : book.hold(token.hash(), oldest()).orElse(null);
          if (cart == null || !book.setQuantity(cart, sku.value(), quantity)) {
            throw new ServiceException(CartErrorCode.NOT_IN_CART, sku + " is not in this cart");
          }
          book.touch(cart, clock.instant());
        });
    return new Changed(read(token), token);
  }

  /** Takes a version out. A cart without it, or no cart at all, is fine, so a second press does no harm. */
  public Changed remove(@Nullable CartToken token, SkuId sku) {
    if (token == null) {
      return new Changed(ShownCart.EMPTY, null);
    }
    boolean found =
        Boolean.TRUE.equals(
            transaction.execute(
                status -> {
                  UUID cart = book.hold(token.hash(), oldest()).orElse(null);
                  if (cart == null) {
                    return false;
                  }
                  if (book.removeLine(cart, sku.value())) {
                    book.touch(cart, clock.instant());
                  }
                  return true;
                }));
    return found ? new Changed(read(token), token) : new Changed(ShownCart.EMPTY, null);
  }

  /** Guest carts that nobody changed for 30 days, at most this many in one go. Returns how many went. */
  int deleteOld(int most) {
    return book.deleteGuestCartsUnchangedSince(oldest(), most);
  }

  private UUID newCart(CartToken token, Instant now) {
    limiter.countConnection(NEW_CARTS);
    return book.create(token.hash(), now);
  }

  /** The cart is held, so nothing changes its lines meanwhile. */
  private void addTo(UUID cart, UUID sku, int quantity, Instant now) {
    var before = book.quantityOf(cart, sku);
    if (before.isPresent()) {
      if (before.get() + quantity > MOST_OF_ONE) {
        throw new ServiceException(
            CartErrorCode.QUANTITY_LIMIT, "the line would hold " + (before.get() + quantity));
      }
      book.setQuantity(cart, sku, before.get() + quantity);
      return;
    }
    if (book.lineCount(cart) >= MOST_LINES) {
      throw new ServiceException(CartErrorCode.CART_FULL, "the cart has " + MOST_LINES + " lines");
    }
    book.addLine(cart, sku, quantity, now);
  }

  /** One question to catalog for all lines. */
  private ShownCart shown(List<CartBook.Line> lines) {
    if (lines.isEmpty()) {
      return ShownCart.EMPTY;
    }
    Map<SkuId, CatalogVersion> versions =
        catalog.versions(lines.stream().map(line -> new SkuId(line.sku())).toList()).stream()
            .collect(Collectors.toMap(CatalogVersion::sku, Function.identity()));
    var shown = new ArrayList<ShownCart.Line>();
    int units = 0;
    Money subtotal = Money.ZERO;
    for (CartBook.Line line : lines) {
      CatalogVersion version = versions.get(new SkuId(line.sku()));
      if (version == null) {
        // Only a version that was never on sale can be deleted, and no cart takes one. So this cannot happen.
        continue;
      }
      Money amount = version.onSale() ? version.price().times(line.quantity()) : null;
      if (amount != null) {
        units += line.quantity();
        subtotal = subtotal.plus(amount);
      }
      shown.add(new ShownCart.Line(version, line.quantity(), amount));
    }
    return new ShownCart(List.copyOf(shown), units, subtotal);
  }

  private Instant oldest() {
    return clock.instant().minus(KEPT);
  }
}
