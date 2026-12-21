package com.polluxkart.cart.internal.web;

import com.polluxkart.cart.internal.CartToken;
import com.polluxkart.cart.internal.Carts;
import com.polluxkart.cart.internal.ShownCart;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.Role;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

/**
 * The cart of whoever asks, signed in or not. No address names a cart: the server finds it by the session or by the
 * cookie, so a request can only ever reach its own. Every answer is the whole cart, with every sum worked out here,
 * and nobody keeps it ({@code no-store}, as every answer that does not say otherwise).
 */
@RestController
class CartController {

  /** The {@code __Host-} name makes the browser refuse it from anywhere but our own address. */
  static final String COOKIE = "__Host-pk_cart";

  private final Carts carts;

  CartController(Carts carts) {
    this.carts = carts;
  }

  /**
   * An empty cart when there is none. It writes nothing and sets no cookie, unless it merges a guest cart into the
   * cart of the account that is signed in.
   */
  @GetMapping("/api/v1/cart")
  View readCart(
      @AuthenticationPrincipal @Nullable UserId user,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(carts.read(ownerOf(user, request)), response);
  }

  /**
   * Puts a version into the cart, or raises how many of it the cart holds. The first one makes the cart, and its
   * cookie. The price that the page showed beside the button lets the cart say later when the price changed.
   */
  @PostMapping("/api/v1/cart/items")
  View addToCart(
      @AuthenticationPrincipal @Nullable UserId user,
      @Valid @RequestBody Addition addition,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(
        carts.add(
            ownerOf(user, request),
            new SkuId(addition.sku()),
            addition.quantity(),
            addition.priceSeenPaise() == null ? null : new Money(addition.priceSeenPaise())),
        response);
  }

  /** Sets how many of a version the cart holds. */
  @PatchMapping("/api/v1/cart/items/{sku}")
  View changeCartItem(
      @AuthenticationPrincipal @Nullable UserId user,
      @PathVariable UUID sku,
      @Valid @RequestBody Change change,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(
        carts.change(ownerOf(user, request), new SkuId(sku), change.quantity()), response);
  }

  /**
   * "OK" on a notice of a new price: the shopper keeps the line at the price that the page showed, and the notice
   * goes. Sent twice, it changes nothing more.
   */
  @PutMapping("/api/v1/cart/items/{sku}/price-seen")
  View seeCartPrice(
      @AuthenticationPrincipal @Nullable UserId user,
      @PathVariable UUID sku,
      @Valid @RequestBody Seen seen,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(
        carts.seePrice(ownerOf(user, request), new SkuId(sku), new Money(seen.priceSeenPaise())),
        response);
  }

  /** Takes a version out. One that is not there is fine, so pressing twice does no harm. */
  @DeleteMapping("/api/v1/cart/items/{sku}")
  View removeCartItem(
      @AuthenticationPrincipal @Nullable UserId user,
      @PathVariable UUID sku,
      HttpServletRequest request,
      HttpServletResponse response) {
    return answer(carts.remove(ownerOf(user, request), new SkuId(sku)), response);
  }

  /** Only on success: a refusal changed nothing, so a guest cart that it would have merged is still there. */
  private static View answer(Carts.Answer answer, HttpServletResponse response) {
    if (answer.token() != null) {
      // Again with each change, because a cart is kept 30 days after its last one.
      cookie(response, answer.token().value(), Carts.KEPT);
    }
    if (answer.forget()) {
      cookie(response, "", Duration.ZERO);
    }
    return View.of(answer.cart());
  }

  private static void cookie(HttpServletResponse response, String value, Duration keep) {
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(COOKIE, value)
            // No script can read it, not even ours.
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path("/")
            .maxAge(keep)
            .build()
            .toString());
  }

  /**
   * The account counts once its owner is fully signed in. An admin who has not entered the code yet has another
   * role, and is a guest here, as everywhere else but the page for the code.
   */
  private static Carts.Owner ownerOf(@Nullable UserId user, HttpServletRequest request) {
    boolean signedIn =
        user != null && Stream.of(Role.values()).map(Role::name).anyMatch(request::isUserInRole);
    Cookie cookie = WebUtils.getCookie(request, COOKIE);
    return new Carts.Owner(signedIn ? user : null, cookie == null ? null : CartToken.of(cookie.getValue()));
  }

  /** The highest price that catalog allows, one crore rupees. A price seen above it cannot have been shown. */
  static final long MOST_PAISE = 1_000_000_000L;

  /**
   * @param sku the id of the version
   * @param quantity how many to add, 1 to 10. A cart holds at most 10 of one version
   * @param priceSeenPaise the price of one that the page showed beside the button, so the cart can say when it
   *     changes. Without it, a new line takes today's price, and a line that is there keeps the one it has. It is
   *     never charged
   */
  record Addition(
      @NotNull UUID sku,
      @NotNull @Min(1) @Max(Carts.MOST_OF_ONE) Integer quantity,
      @Nullable @Min(1) @Max(MOST_PAISE) Long priceSeenPaise) {}

  /** @param quantity how many the cart holds from now on, 1 to 10 */
  record Change(@NotNull @Min(1) @Max(Carts.MOST_OF_ONE) Integer quantity) {}

  /** @param priceSeenPaise the price of one that the page showed on the line. It is never charged */
  record Seen(@NotNull @Min(1) @Max(MOST_PAISE) Long priceSeenPaise) {}

  /**
   * @param lines the newest first
   * @param units how many things the lines on sale hold together
   * @param subtotalPaise the sum of the lines on sale, at today's prices, with all taxes
   * @param leftOut how many versions did not fit when a guest cart joined this one at sign-in, because a cart holds
   *     at most 50. 0 when none, and again after the next change of the cart
   */
  record View(List<Line> lines, int units, long subtotalPaise, int leftOut) {

    static View of(ShownCart cart) {
      return new View(
          cart.lines().stream().map(Line::of).toList(),
          cart.units(),
          cart.subtotal().paise(),
          cart.leftOut());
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
   * @param mergedQuantity how many both carts held of it together when a guest cart joined this one at sign-in,
   *     before the limit of 10. Null when only one of them held it, and again after the shopper changes this line
   * @param priceChange whether today's price is higher or lower than the price that the shopper chose the line at.
   *     Null when it is the same, when the cart does not know that price, and for a line that is not on sale
   * @param priceSeenPaise the price of one that the shopper chose the line at, only when {@code priceChange} says
   *     that today's is another. It is never charged
   * @param stock whether the line can be ordered as it is now, without saying how many units there are. Null for a
   *     line that is not on sale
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
      @Nullable Long amountPaise,
      @Nullable Integer mergedQuantity,
      ShownCart.@Nullable PriceChange priceChange,
      @Nullable Long priceSeenPaise,
      ShownCart.@Nullable Stock stock) {

    static Line of(ShownCart.Line line) {
      CatalogVersion version = line.version();
      Money amount = line.amount();
      boolean onSale = amount != null;
      ShownCart.PriceChange change = line.priceChange();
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
          onSale ? amount.paise() : null,
          line.mergedQuantity(),
          change,
          change == null ? null : Objects.requireNonNull(line.priceSeen()).paise(),
          line.stock());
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
