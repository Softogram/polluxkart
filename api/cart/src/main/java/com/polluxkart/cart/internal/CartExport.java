package com.polluxkart.cart.internal;

import com.polluxkart.cart.api.CartDataApi;
import com.polluxkart.cart.api.SavedCart;
import com.polluxkart.cart.api.SavedWish;
import com.polluxkart.cart.internal.persistence.CartRecords;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Cart's part of a shopper's copy of their data: the account's cart and its wishlist, with the names that catalog
 * knows.
 */
@Service
class CartExport implements CartDataApi {

  private final CartRecords records;
  private final CatalogApi catalog;
  private final Wishlists wishlists;

  CartExport(CartRecords records, CatalogApi catalog, Wishlists wishlists) {
    this.records = records;
    this.catalog = catalog;
    this.wishlists = wishlists;
  }

  @Override
  public List<SavedWish> wishlistOf(UserId user) {
    return wishlists.read(user).wishes().stream()
        .map(
            wish ->
                new SavedWish(
                    wish.product().id().value(),
                    wish.product().name(),
                    wish.product().brand(),
                    wish.addedAt()))
        .toList();
  }

  @Override
  public @Nullable SavedCart cartOf(UserId user) {
    CartRecords.Kept kept = records.ofAccount(user.value()).orElse(null);
    if (kept == null) {
      return null;
    }
    // One question for all lines: a cart holds at most 50, and catalog answers for 100.
    Map<SkuId, CatalogVersion> versions =
        kept.lines().isEmpty()
            ? Map.of()
            : catalog
                .versions(kept.lines().stream().map(line -> new SkuId(line.sku())).toList())
                .stream()
                .collect(Collectors.toMap(CatalogVersion::sku, Function.identity()));
    return new SavedCart(
        kept.createdAt(),
        kept.changedAt(),
        kept.lines().stream()
            .map(
                line -> {
                  SkuId sku = new SkuId(line.sku());
                  CatalogVersion version = versions.get(sku);
                  return new SavedCart.Line(
                      sku,
                      version == null ? null : version.name(),
                      version == null ? null : version.brand(),
                      version == null ? null : version.choices(),
                      line.quantity(),
                      line.addedAt());
                })
            .toList());
  }
}
