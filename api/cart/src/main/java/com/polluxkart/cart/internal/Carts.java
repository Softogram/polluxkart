package com.polluxkart.cart.internal;

import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The carts of guests and of accounts: which versions and how many, never a price that anybody pays. Catalog and
 * inventory are asked before a transaction opens or after it ended, and every change of one cart holds its row, so two
 * presses at the same moment add up.
 *
 * <p>A line remembers the price that the shopper chose it at, only to say when today's price is another. It moves
 * only to a price that the page says it showed: with "Add to cart", and with "OK" on such a notice. A read never
 * moves it, so a notice cannot end on a page where nobody saw it.
 *
 * <p>A request of somebody who is signed in, with the cookie of a guest cart, first merges that guest cart into the
 * account's cart, in the same transaction as the change. The guest cart is deleted there, so it merges once. The
 * account's cart is always held before the guest cart, so two requests never wait for each other.
 */
@Service
public class Carts {

  private static final Logger LOG = LoggerFactory.getLogger(Carts.class);

  /** The most of one version in a cart (delegated choice, 2026-12-21). */
  public static final int MOST_OF_ONE = 10;

  /** The most different versions in a cart, also after a merge. Catalog answers for all of them in one question. */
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

  /**
   * Whom a request comes from.
   *
   * @param account of a shopper or an admin who is signed in. Null for a guest, and for an admin who has not entered
   *     the code yet
   * @param guest the token of the guest cookie, or none
   */
  public record Owner(@Nullable UserId account, @Nullable CartToken guest) {}

  /**
   * What a request gives back.
   *
   * @param token whose cookie lasts 30 days more, or none. Only for a guest
   * @param forget whether the browser is to forget its guest cookie, because its cart joined the account's, or was
   *     gone already
   */
  public record Answer(ShownCart cart, @Nullable CartToken token, boolean forget) {}

  /** A cart that is held until the transaction ends, and the merge that a request made into it, if any. */
  private record Held(UUID cart, @Nullable Merge merge) {}

  /**
   * @param arrived how many lines of the guest cart came
   * @param leftOut how many versions did not fit
   */
  private record Merge(int arrived, int leftOut) {}

  /**
   * The cart of this request, or an empty one. It writes nothing, unless it merges a guest cart into the account's.
   */
  public Answer read(Owner owner) {
    if (owner.account() == null) {
      return new Answer(ofGuest(owner.guest()), null, false);
    }
    if (owner.guest() != null) {
      transaction.executeWithoutResult(status -> noted(ofAccount(owner, false, clock.instant())));
    }
    return answerOfAccount(owner);
  }

  /**
   * Adds units of a version, or raises the quantity of its line. A guest without a cart of their own gets a new cart
   * with a new token, and an account without one gets its cart.
   *
   * @param quantity 1 to {@link #MOST_OF_ONE}
   * @param priceSeen the price of one that the page showed beside the button, or null. A new line without it takes
   *     today's price, and a line that is there keeps the one it has
   */
  public Answer add(Owner owner, SkuId sku, int quantity, @Nullable Money priceSeen) {
    CatalogVersion version =
        catalog.versions(List.of(sku)).stream()
            .filter(CatalogVersion::onSale)
            .findFirst()
            .orElseThrow(() -> new ServiceException(CartErrorCode.NOT_ON_SALE, sku + " is not on sale"));
    if (inventory.available(List.of(version.sku())).getFirst().units() < 1) {
      throw new ServiceException(CartErrorCode.OUT_OF_STOCK, sku + " is out of stock");
    }
    if (owner.account() != null) {
      transaction.executeWithoutResult(
          status -> {
            Instant now = clock.instant();
            Held held = Objects.requireNonNull(ofAccount(owner, true, now));
            addTo(held.cart(), version, quantity, priceSeen, now);
            book.touch(held.cart(), now);
            noted(held);
          });
      return answerOfAccount(owner);
    }
    CartToken token = owner.guest();
    CartToken used =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
                  Instant now = clock.instant();
                  var held = token == null ? null : book.hold(token.hash(), oldest()).orElse(null);
                  CartToken kept = held == null ? CartToken.create() : token;
                  UUID cart = held == null ? newCart(kept, now) : held;
                  addTo(cart, version, quantity, priceSeen, now);
                  book.touch(cart, now);
                  return kept;
                }));
    return new Answer(ofGuest(used), used, false);
  }

  /**
   * Sets how many of a version the cart holds.
   *
   * @param quantity 1 to {@link #MOST_OF_ONE}
   */
  public Answer change(Owner owner, SkuId sku, int quantity) {
    return changeLine(owner, sku, cart -> book.setQuantity(cart, sku.value(), quantity));
  }

  /**
   * The shopper has seen today's price of a line, which the page showed them, and keeps the line at it: its notice of
   * a new price goes. The quantity stays.
   *
   * @param priceSeen the price of one that the page showed on the line. When today's price is another again, the
   *     cart says so from this one
   */
  public Answer seePrice(Owner owner, SkuId sku, Money priceSeen) {
    return changeLine(owner, sku, cart -> book.seePrice(cart, sku.value(), priceSeen.paise()));
  }

  /** A change of one line that the cart holds, which counts as a change of the cart. */
  private Answer changeLine(Owner owner, SkuId sku, Predicate<UUID> changedIn) {
    transaction.executeWithoutResult(
        status -> {
          Instant now = clock.instant();
          Held held = heldOf(owner, now);
          if (held == null || !changedIn.test(held.cart())) {
            throw new ServiceException(CartErrorCode.NOT_IN_CART, sku + " is not in this cart");
          }
          book.touch(held.cart(), now);
          noted(held);
        });
    return owner.account() != null
        ? answerOfAccount(owner)
        : new Answer(ofGuest(owner.guest()), owner.guest(), false);
  }

  /** Takes a version out. A cart without it, or no cart at all, is fine, so a second press does no harm. */
  public Answer remove(Owner owner, SkuId sku) {
    if (owner.account() == null && owner.guest() == null) {
      return new Answer(ShownCart.EMPTY, null, false);
    }
    boolean found =
        Boolean.TRUE.equals(
            transaction.execute(
                status -> {
                  Instant now = clock.instant();
                  Held held = heldOf(owner, now);
                  if (held == null) {
                    return false;
                  }
                  if (book.removeLine(held.cart(), sku.value())) {
                    book.touch(held.cart(), now);
                  }
                  noted(held);
                  return true;
                }));
    if (owner.account() != null) {
      return answerOfAccount(owner);
    }
    return found
        ? new Answer(ofGuest(owner.guest()), owner.guest(), false)
        : new Answer(ShownCart.EMPTY, null, false);
  }

  /** Guest carts that nobody changed for 30 days, at most this many in one go. Returns how many went. */
  int deleteOld(int most) {
    return book.deleteGuestCartsUnchangedSince(oldest(), most);
  }

  /** The cart that a change means, held, or none. It never makes one. */
  private @Nullable Held heldOf(Owner owner, Instant now) {
    if (owner.account() != null) {
      return ofAccount(owner, false, now);
    }
    CartToken token = owner.guest();
    return token == null ? null : book.hold(token.hash(), oldest()).map(cart -> new Held(cart, null)).orElse(null);
  }

  /**
   * The account's cart, held until the transaction ends, with the guest cart of the request merged into it first.
   * Null when the account has no cart, there is nothing to merge, and {@code make} is false, so a look writes nothing.
   */
  private @Nullable Held ofAccount(Owner owner, boolean make, Instant now) {
    UUID account = Objects.requireNonNull(owner.account()).value();
    CartToken guest = owner.guest();
    // Not held yet: the account's cart is always held first, and the guest cart after it.
    boolean toMerge = guest != null && book.findGuest(guest.hash(), oldest()).isPresent();
    if (!make && !toMerge) {
      return book.holdOfAccount(account).map(cart -> new Held(cart, null)).orElse(null);
    }
    UUID cart = book.holdOrMakeOfAccount(account, now);
    // Another request may have merged it in the meantime, and then it is gone.
    UUID guestCart = toMerge ? book.hold(guest.hash(), oldest()).orElse(null) : null;
    return new Held(cart, guestCart == null ? null : merge(guestCart, cart));
  }

  /** Both carts are held. The number of statements does not depend on the number of lines. */
  private Merge merge(UUID guest, UUID account) {
    int arrived = book.moveLines(guest, account, MOST_OF_ONE);
    int leftOut = book.keepNewest(account, MOST_LINES);
    book.delete(guest);
    LOG.atInfo()
        .addKeyValue("event", "guest_cart_merged")
        .addKeyValue("lines", arrived)
        .addKeyValue("leftOut", leftOut)
        .log("a guest cart joined the cart of an account");
    return new Merge(arrived, leftOut);
  }

  /** The note of a merge is written last, so that the change in the same request does not take it away. */
  private void noted(@Nullable Held held) {
    if (held != null && held.merge() != null) {
      book.noteLeftOut(held.cart(), held.merge().leftOut());
    }
  }

  private Answer answerOfAccount(Owner owner) {
    UUID account = Objects.requireNonNull(owner.account()).value();
    return new Answer(shown(book.ofAccount(account)), null, owner.guest() != null);
  }

  private ShownCart ofGuest(@Nullable CartToken token) {
    return token == null ? ShownCart.EMPTY : shown(book.ofGuest(token.hash(), oldest()));
  }

  private UUID newCart(CartToken token, Instant now) {
    limiter.countConnection(NEW_CARTS);
    return book.create(token.hash(), now);
  }

  /** The cart is held, so nothing changes its lines meanwhile. */
  private void addTo(
      UUID cart, CatalogVersion version, int quantity, @Nullable Money priceSeen, Instant now) {
    UUID sku = version.sku().value();
    var before = book.quantityOf(cart, sku);
    if (before.isPresent()) {
      if (before.get() + quantity > MOST_OF_ONE) {
        throw new ServiceException(
            CartErrorCode.QUANTITY_LIMIT, "the line would hold " + (before.get() + quantity));
      }
      book.setQuantity(cart, sku, before.get() + quantity);
      if (priceSeen != null) {
        book.seePrice(cart, sku, priceSeen.paise());
      }
      return;
    }
    if (book.lineCount(cart) >= MOST_LINES) {
      throw new ServiceException(CartErrorCode.CART_FULL, "the cart has " + MOST_LINES + " lines");
    }
    book.addLine(cart, sku, quantity, (priceSeen != null ? priceSeen : version.price()).paise(), now);
  }

  /** One question to catalog for all lines, and one to inventory for those on sale. */
  private ShownCart shown(CartBook.Contents contents) {
    List<CartBook.Line> lines = contents.lines();
    if (lines.isEmpty()) {
      return ShownCart.EMPTY;
    }
    Map<SkuId, CatalogVersion> versions =
        catalog.versions(lines.stream().map(line -> new SkuId(line.sku())).toList()).stream()
            .collect(Collectors.toMap(CatalogVersion::sku, Function.identity()));
    Map<SkuId, Integer> available =
        availableOf(
            versions.values().stream().filter(CatalogVersion::onSale).map(CatalogVersion::sku).toList());
    var shown = new ArrayList<ShownCart.Line>();
    int units = 0;
    Money subtotal = Money.ZERO;
    for (CartBook.Line line : lines) {
      CatalogVersion version = versions.get(new SkuId(line.sku()));
      if (version == null) {
        // Only a version that was never on sale can be deleted, and no cart takes one. So this cannot happen.
        continue;
      }
      if (!version.onSale()) {
        shown.add(new ShownCart.Line(version, line.quantity(), null, line.mergedQuantity(), null, null));
        continue;
      }
      Money amount = version.price().times(line.quantity());
      units += line.quantity();
      subtotal = subtotal.plus(amount);
      Long seen = line.priceSeenPaise();
      ShownCart.Stock stock =
          available == null
              ? ShownCart.Stock.NOT_CHECKED
              : ShownCart.Stock.of(available.get(version.sku()), line.quantity());
      shown.add(
          new ShownCart.Line(
              version,
              line.quantity(),
              amount,
              line.mergedQuantity(),
              seen == null ? null : new Money(seen),
              stock));
    }
    return new ShownCart(List.copyOf(shown), units, subtotal, contents.leftOut());
  }

  /**
   * How many units of each version can be bought now, with one question, or null when inventory did not answer. The
   * cart then shows every line without a word about stock: it never claims what nobody could check.
   */
  private @Nullable Map<SkuId, Integer> availableOf(List<SkuId> skus) {
    if (skus.isEmpty()) {
      return Map.of();
    }
    try {
      return inventory.available(skus).stream()
          .collect(Collectors.toMap(Available::sku, Available::units));
    } catch (RuntimeException e) {
      LOG.atWarn()
          .setCause(e)
          .addKeyValue("event", "cart_stock_not_checked")
          .addKeyValue("lines", skus.size())
          .log("inventory did not answer, so the cart says nothing about stock");
      return null;
    }
  }

  private Instant oldest() {
    return clock.instant().minus(KEPT);
  }
}
