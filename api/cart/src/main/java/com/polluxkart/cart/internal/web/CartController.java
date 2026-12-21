package com.polluxkart.cart.internal.web;

import com.polluxkart.cart.internal.CartToken;
import com.polluxkart.cart.internal.Carts;
import com.polluxkart.cart.internal.ShownCart;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

/**
 * The cart of the browser that asks, for everybody, signed in or not. No address names a cart: the server finds it
 * by the cookie, so a browser can only ever reach its own. Every answer is the whole cart, with every sum worked
 * out here, and nobody keeps it ({@code no-store}, as every answer that does not say otherwise).
 */
@RestController
class CartController {

  /** The {@code __Host-} name makes the browser refuse it from anywhere but our own address. */
  static final String COOKIE = "__Host-pk_cart";

  private final Carts carts;

  CartController(Carts carts) {
    this.carts = carts;
  }

  /** An empty cart when this browser has none. It writes nothing, and it sets no cookie. */
  @GetMapping("/api/v1/cart")
  View readCart(HttpServletRequest request) {
    return View.of(carts.read(tokenIn(request)));
  }

  /**
   * Puts a version into the cart, or raises how many of it the cart holds. The first one makes the cart, and its
   * cookie.
   */
  @PostMapping("/api/v1/cart/items")
  View addToCart(
      @Valid @RequestBody Addition addition,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(
        carts.add(tokenIn(request), new SkuId(addition.sku()), addition.quantity()), response);
  }

  /** Sets how many of a version the cart holds. */
  @PatchMapping("/api/v1/cart/items/{sku}")
  View changeCartItem(
      @PathVariable UUID sku,
      @Valid @RequestBody Change change,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(carts.change(tokenIn(request), new SkuId(sku), change.quantity()), response);
  }

  /** Takes a version out. One that is not there is fine, so pressing twice does no harm. */
  @DeleteMapping("/api/v1/cart/items/{sku}")
  View removeCartItem(
      @PathVariable UUID sku, HttpServletRequest request, HttpServletResponse response) {
    return answer(carts.remove(tokenIn(request), new SkuId(sku)), response);
  }

  private static View answer(Carts.Changed changed, HttpServletResponse response) {
    if (changed.token() != null) {
      // Again with each change, because a cart is kept 30 days after its last one.
      response.addHeader(
          HttpHeaders.SET_COOKIE,
          ResponseCookie.from(COOKIE, changed.token().value())
              // No script can read it, not even ours.
              .httpOnly(true)
              .secure(true)
              .sameSite("Lax")
              .path("/")
              .maxAge(Carts.KEPT)
              .build()
              .toString());
    }
    return View.of(changed.cart());
  }

  private static @Nullable CartToken tokenIn(HttpServletRequest request) {
    Cookie cookie = WebUtils.getCookie(request, COOKIE);
    return cookie == null ? null : CartToken.of(cookie.getValue());
  }

  /**
   * @param sku the id of the version
   * @param quantity how many to add, 1 to 10. A cart holds at most 10 of one version
   */
  record Addition(@NotNull UUID sku, @NotNull @Min(1) @Max(Carts.MOST_OF_ONE) Integer quantity) {}

  /** @param quantity how many the cart holds from now on, 1 to 10 */
  record Change(@NotNull @Min(1) @Max(Carts.MOST_OF_ONE) Integer quantity) {}

  /**
   * @param lines the newest first
   * @param units how many things the lines on sale hold together
   * @param subtotalPaise the sum of the lines on sale, at today's prices, with all taxes
   */
  record View(List<Line> lines, int units, long subtotalPaise) {

    static View of(ShownCart cart) {
      return new View(
          cart.lines().stream().map(Line::of).toList(), cart.units(), cart.subtotal().paise());
    }
  }

  /**
   * One version in the cart.
   *
   * @param sku the id of the version
   * @param slug the last part of the address of its product
   * @param name of its product
   * @param choices what makes it different from the other versions, such as "Black, 128 GB". Empty for a product
   *     with one version
   * @param options the same choices by the key of their field, as the address of the version's page names them
   * @param onSale whether it can be bought now. A line that cannot has no prices, and counts in no sum
   * @param pricePaise the price of one, today
   * @param discountPercent how much less than the MRP that is, rounded down
   * @param amountPaise the price times the quantity
   */
  record Line(
      UUID sku,
      String slug,
      String name,
      String brand,
      String choices,
      Map<String, String> options,
      @Nullable Picture picture,
      int quantity,
      boolean onSale,
      @Nullable Long pricePaise,
      @Nullable Long mrpPaise,
      @Nullable Integer discountPercent,
      @Nullable Long amountPaise) {

    static Line of(ShownCart.Line line) {
      CatalogVersion version = line.version();
      Money amount = line.amount();
      boolean onSale = amount != null;
      return new Line(
          version.sku().value(),
          version.slug(),
          version.name(),
          version.brand(),
          version.choices(),
          version.options(),
          Picture.of(version.picture()),
          line.quantity(),
          onSale,
          onSale ? version.price().paise() : null,
          onSale ? version.mrp().paise() : null,
          onSale ? version.discountPercent() : null,
          onSale ? amount.paise() : null);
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
