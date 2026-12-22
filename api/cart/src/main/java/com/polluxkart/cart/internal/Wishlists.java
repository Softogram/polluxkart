package com.polluxkart.cart.internal;

import com.polluxkart.cart.internal.persistence.WishlistBook;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The wishlist of an account: the products that its shopper saved for later. Only an account has one, and every
 * method takes the account of the request, so nobody can reach another's. Catalog is asked before a transaction opens
 * or after it ended, and every change holds the account's wishlist, so two changes at the same moment wait for each
 * other.
 */
@Service
public class Wishlists {

  /** The most products in a wishlist (delegated choice, 2026-12-22). Catalog answers for all of them at once. */
  public static final int MOST = 100;

  private final WishlistBook book;
  private final CatalogApi catalog;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Wishlists(
      WishlistBook book, CatalogApi catalog, PlatformTransactionManager transactions, Clock clock) {
    this.book = book;
    this.catalog = catalog;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /** The wishlist, the newest first. It writes nothing. */
  public ShownWishlist read(UserId user) {
    List<WishlistBook.Wish> wishes = book.of(user.value());
    if (wishes.isEmpty()) {
      return ShownWishlist.EMPTY;
    }
    // One question for all wishes: a wishlist holds at most 100, and catalog answers for 100.
    Map<ProductId, CatalogProduct> products =
        catalog.products(wishes.stream().map(wish -> new ProductId(wish.product())).toList()).stream()
            .collect(Collectors.toMap(CatalogProduct::id, Function.identity()));
    return new ShownWishlist(
        wishes.stream()
            // A product that was ever on sale is never deleted, so catalog knows every one.
            .filter(wish -> products.containsKey(new ProductId(wish.product())))
            .map(wish -> new ShownWishlist.Wish(products.get(new ProductId(wish.product())), wish.addedAt()))
            .toList());
  }

  /** Puts a product on sale into the wishlist. One that is there already keeps its place, and is no new wish. */
  public ShownWishlist add(UserId user, ProductId product) {
    boolean onSale = catalog.products(List.of(product)).stream().anyMatch(CatalogProduct::onSale);
    if (!onSale) {
      throw new ServiceException(CartErrorCode.PRODUCT_NOT_ON_SALE, product + " is not on sale");
    }
    transaction.executeWithoutResult(
        status -> {
          Instant now = clock.instant();
          book.holdOrMake(user.value(), now);
          if (book.has(user.value(), product.value())) {
            return;
          }
          if (book.count(user.value()) >= MOST) {
            throw new ServiceException(CartErrorCode.WISHLIST_FULL, "the wishlist has " + MOST + " products");
          }
          book.add(user.value(), product.value(), now);
        });
    return read(user);
  }

  /** Takes a product out. One that is not there is fine, so a second press does no harm. */
  public ShownWishlist remove(UserId user, ProductId product) {
    transaction.executeWithoutResult(
        status -> {
          if (book.hold(user.value())) {
            book.remove(user.value(), product.value());
          }
        });
    return read(user);
  }

  /** What the wishlist holds, with the products as catalog knows them now. */
  public record ShownWishlist(List<Wish> wishes) {

    public static final ShownWishlist EMPTY = new ShownWishlist(List.of());

    public ShownWishlist {
      wishes = List.copyOf(wishes);
    }

    public record Wish(CatalogProduct product, Instant addedAt) {

      public Wish {
        Objects.requireNonNull(product, "product");
      }
    }
  }
}
