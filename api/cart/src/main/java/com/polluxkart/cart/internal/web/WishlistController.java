package com.polluxkart.cart.internal.web;

import com.polluxkart.cart.internal.Wishlists;
import com.polluxkart.cart.internal.Wishlists.ShownWishlist;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The wishlist of whoever is signed in. Only a shopper or an admin who is fully signed in gets here
 * ({@code SecurityConfiguration}). No address names a wishlist: the account comes from the session, so a request can
 * only ever reach its own. Every answer is the whole wishlist, with today's prices, and nobody keeps it
 * ({@code no-store}, as every answer that does not say otherwise).
 */
@RestController
class WishlistController {

  private final Wishlists wishlists;

  WishlistController(Wishlists wishlists) {
    this.wishlists = wishlists;
  }

  /** It writes nothing. */
  @GetMapping("/api/v1/wishlist")
  View readWishlist(@AuthenticationPrincipal UserId user) {
    return View.of(wishlists.read(user));
  }

  /** Puts a product into the wishlist. One that is there already keeps its place. */
  @PostMapping("/api/v1/wishlist/items")
  View addToWishlist(@AuthenticationPrincipal UserId user, @Valid @RequestBody Addition addition) {
    return View.of(wishlists.add(user, new ProductId(addition.product())));
  }

  /** Takes a product out. One that is not there is fine, so pressing twice does no harm. */
  @DeleteMapping("/api/v1/wishlist/items/{product}")
  View removeFromWishlist(@AuthenticationPrincipal UserId user, @PathVariable UUID product) {
    return View.of(wishlists.remove(user, new ProductId(product)));
  }

  /** @param product the id of the product, as its page and its card name it */
  record Addition(@NotNull UUID product) {}

  /** @param items the newest first */
  record View(List<Item> items) {

    static View of(ShownWishlist wishlist) {
      return new View(wishlist.wishes().stream().map(wish -> Item.of(wish.product())).toList());
    }
  }

  /**
   * One product in the wishlist, as a card in a list shows it.
   *
   * @param product its id
   * @param slug the last part of the address of its page
   * @param onSale whether it can be bought now. One that cannot has no prices
   * @param pricePaise the lowest price of its versions on sale, with all taxes
   * @param mrpPaise of that version
   * @param discountPercent how much less than the MRP that is, rounded down
   * @param severalPrices whether another of its versions costs more, so that the price needs a "from"
   * @param onlyVersion the id of its version when exactly one is on sale, which can go into the cart without a
   *     choice. Null when several are, because the wishlist cannot know which one the shopper wants
   */
  record Item(
      UUID product,
      String slug,
      String name,
      String brand,
      @Nullable Picture picture,
      boolean onSale,
      @Nullable Long pricePaise,
      @Nullable Long mrpPaise,
      @Nullable Integer discountPercent,
      boolean severalPrices,
      @Nullable UUID onlyVersion) {

    static Item of(CatalogProduct product) {
      Money price = product.price();
      Money mrp = product.mrp();
      boolean onSale = product.onSale() && price != null && mrp != null;
      SkuId only = product.onlyVersion();
      return new Item(
          product.id().value(),
          product.slug(),
          product.name(),
          product.brand(),
          Picture.of(product.picture()),
          onSale,
          onSale ? price.paise() : null,
          onSale ? mrp.paise() : null,
          onSale ? product.discountPercent() : null,
          onSale && product.severalPrices(),
          onSale && only != null ? only.value() : null);
    }
  }

  /**
   * @param files the same picture in several sizes, the smallest first
   * @param alt what is to be seen on it
   */
  record Picture(List<PictureFile> files, String alt) {

    static @Nullable Picture of(@Nullable CatalogPicture picture) {
      return picture == null
          ? null
          : new Picture(
              picture.files().stream()
                  .map(file -> new PictureFile(file.address(), file.width(), file.height()))
                  .toList(),
              picture.alt());
    }
  }

  /** @param width in pixels, as {@code height} */
  record PictureFile(String address, int width, int height) {}
}
