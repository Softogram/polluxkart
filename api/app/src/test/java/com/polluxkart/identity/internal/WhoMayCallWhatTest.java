package com.polluxkart.identity.internal;

import static com.polluxkart.identity.internal.WhoMayCallWhatTest.Visitor.ADMIN;
import static com.polluxkart.identity.internal.WhoMayCallWhatTest.Visitor.ADMIN_WITHOUT_CODE;
import static com.polluxkart.identity.internal.WhoMayCallWhatTest.Visitor.SHOPPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Calls every address of the API as each kind of visitor. The addresses come from the running program, so a
 * new one fails here until somebody says who may call it. In the first version of the shop, everybody with
 * an account could change products and orders, because nobody had to say it.
 */
class WhoMayCallWhatTest extends IdentityIntegrationTest {

  private static final String ADMIN_AREA = "/api/v1/admin/";

  private static final Set<String> EVERYBODY =
      Set.of(
          "GET /api/v1/health",
          "GET /api/v1/csrf",
          "GET /api/v1/categories",
          "GET /api/v1/categories/{slug}/products",
          "GET /api/v1/brands",
          "GET /api/v1/brands/{slug}",
          "GET /api/v1/brands/{slug}/products",
          "GET /api/v1/products",
          "GET /api/v1/products/{slug}",
          "GET /api/v1/compare",
          "GET /api/v1/product-addresses",
          "GET /api/v1/search",
          "GET /api/v1/availability",
          "GET /api/v1/delivery-estimate",
          // Only published reviews (#160).
          "GET /api/v1/reviews",
          "GET /api/v1/reviews/summaries",
          // Who sells, which every page shows by law (#171).
          "GET /api/v1/seller",
          // The sentence above the header of every page (#438).
          "GET /api/v1/news-bar",
          "GET /api/v1/auth/session",
          "GET /api/v1/auth/google/start",
          "GET /api/v1/auth/google/callback",
          "POST /api/v1/auth/register",
          "POST /api/v1/auth/verify-email",
          "POST /api/v1/auth/password-reset/request",
          "POST /api/v1/auth/password-reset/confirm",
          "POST /api/v1/auth/login",
          "POST /api/v1/auth/logout",
          "GET /api/v1/cart",
          "POST /api/v1/cart/items",
          "PATCH /api/v1/cart/items/{sku}",
          "DELETE /api/v1/cart/items/{sku}",
          "PUT /api/v1/cart/items/{sku}/price-seen",
          // A page can break for a stranger too (#178).
          "POST /api/v1/error-reports",
          // Razorpay's servers: the signature over the bytes is the only proof (#140).
          "POST /api/v1/webhooks/razorpay");

  /** For their own account. Something that only an admin should do belongs below {@link #ADMIN_AREA}. */
  private static final Set<String> SIGNED_IN =
      Set.of(
          "GET /api/v1/me",
          "PUT /api/v1/me/name",
          "POST /api/v1/me/password",
          "GET /api/v1/me/sessions",
          "DELETE /api/v1/me/sessions/{id}",
          "POST /api/v1/auth/logout-others",
          "GET /api/v1/me/addresses",
          "POST /api/v1/me/addresses",
          "PUT /api/v1/me/addresses/{id}",
          "DELETE /api/v1/me/addresses/{id}",
          "POST /api/v1/me/addresses/{id}/default",
          "GET /api/v1/me/consents",
          "PUT /api/v1/me/consents/marketing-emails",
          "POST /api/v1/me/data-export",
          "GET /api/v1/me/deletion",
          "POST /api/v1/me/deletion",
          "GET /api/v1/wishlist",
          "POST /api/v1/wishlist/items",
          "DELETE /api/v1/wishlist/items/{product}",
          "POST /api/v1/checkout/quote",
          "POST /api/v1/orders",
          "GET /api/v1/orders",
          "GET /api/v1/orders/{number}",
          "POST /api/v1/orders/{number}/payments",
          "POST /api/v1/orders/{number}/payments/verify",
          "POST /api/v1/orders/{number}/buy-again",
          "GET /api/v1/orders/{number}/invoice",
          "GET /api/v1/orders/{number}/credit-note",
          "GET /api/v1/orders/{number}/delivery-challan",
          "POST /api/v1/orders/{number}/cancellation",
          // An admin reads only that they write none (#160).
          "GET /api/v1/reviews/mine/{product}");

  /** For shoppers alone: a review by somebody who works for the shop is not independent (#160). */
  private static final Set<String> SHOPPERS_ONLY =
      Set.of(
          "POST /api/v1/reviews/mine/{product}",
          "PUT /api/v1/reviews/mine/{product}",
          "DELETE /api/v1/reviews/mine/{product}");

  private static final Set<String> ADMIN_WHO_NEEDS_A_CODE =
      Set.of(
          "GET /api/v1/me/authenticator",
          "POST /api/v1/me/authenticator",
          "POST /api/v1/auth/code");

  enum Visitor {
    STRANGER("unauthenticated"),
    SHOPPER("forbidden"),
    ADMIN_WITHOUT_CODE("totp_required"),
    ADMIN("forbidden");

    /** What they read where they may not go. */
    private final String refusal;

    Visitor(String refusal) {
      this.refusal = refusal;
    }
  }

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping routes;

  @Autowired private Sessions sessions;

  private UserId shopper;
  private UserId admin;

  @BeforeEach
  void aShopperAndAnAdmin() {
    shopper = new UserId(addAccount("rahul@example.com"));
    admin = new UserId(addAccount(PRIYA));
    database.update("UPDATE identity.users SET role = 'ADMIN' WHERE id = ?", admin.value());
  }

  @Test
  void everyAddressSaysWhoMayCallIt() {
    var said = new ArrayList<String>();
    List.of(EVERYBODY, SIGNED_IN, SHOPPERS_ONLY, ADMIN_WHO_NEEDS_A_CODE).forEach(said::addAll);

    assertThat(addresses())
        .filteredOn(address -> !isForAdmins(address))
        .as("name it in one of the lists of this test, or move it below " + ADMIN_AREA)
        .containsExactlyInAnyOrderElementsOf(said);
  }

  @Test
  void andNobodyElseGetsIn() {
    var wrong = new TreeMap<String, String>();
    int forAdmins = 0;
    for (String address : addresses()) {
      forAdmins += isForAdmins(address) ? 1 : 0;
      for (Visitor visitor : Visitor.values()) {
        Answer answer = call(visitor, address);
        boolean gotIn = !Set.of(401, 403).contains(answer.status());
        boolean asSaid = mayCall(address).contains(visitor) ? gotIn : isRefusal(answer, visitor);
        if (!asSaid) {
          wrong.put(address + " as " + visitor, answer.status() + " " + answer.code());
        }
      }
    }

    assertThat(wrong).isEmpty();
    // Otherwise a mistake in this test could hide that it tries nothing.
    assertThat(forAdmins).as("addresses for admins").isPositive();
    assertThat(addresses()).contains("GET " + ADMIN_AREA + "catalog/categories/{id}");
  }

  /** The rule and the router must read an address in the same way. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/admin/catalog/categories/",
        "/api/v1/ADMIN/catalog/categories",
        "/API/v1/admin/catalog/categories",
        "/api/v1/%61dmin/catalog/categories",
        "/api/v1/admin%2Fcatalog/categories",
        "/api/v1//admin/catalog/categories",
        "/api/v1/me/../admin/catalog/categories",
        "/api/v1/me/%2e%2e/admin/catalog/categories",
        "/api/v1/admin;x=1/catalog/categories",
        "/api/v1/admin/catalog/categories.json",
        "/api/v1/admin/catalog/categories%00"
      })
  void anotherSpellingOpensNothing(String path) {
    for (Visitor visitor : EnumSet.complementOf(EnumSet.of(ADMIN))) {
      Answer answer = as(visitor).call("GET", path);

      assertThat(answer.status()).as("%s", visitor).isBetween(400, 404);
      assertThat(answer.body()).doesNotContainIgnoringCase("tomcat", "apache");
    }
  }

  /** Every method and address that the program knows, but not the ones that other tests add. */
  private List<String> addresses() {
    var addresses = new ArrayList<String>();
    routes
        .getHandlerMethods()
        .keySet()
        .forEach(
            route -> {
              for (String path : route.getPatternValues()) {
                if (path.startsWith("/api/v1/test/") || path.equals("/error")) {
                  continue;
                }
                var methods = route.getMethodsCondition().getMethods();
                assertThat(methods).as("methods of " + path).isNotEmpty();
                methods.forEach(method -> addresses.add(method + " " + path));
              }
            });
    return addresses;
  }

  private static boolean isForAdmins(String address) {
    return address.split(" ")[1].startsWith(ADMIN_AREA);
  }

  private static Set<Visitor> mayCall(String address) {
    if (EVERYBODY.contains(address)) {
      return EnumSet.allOf(Visitor.class);
    }
    if (SIGNED_IN.contains(address)) {
      return EnumSet.of(SHOPPER, ADMIN);
    }
    if (SHOPPERS_ONLY.contains(address)) {
      return EnumSet.of(SHOPPER);
    }
    if (ADMIN_WHO_NEEDS_A_CODE.contains(address)) {
      return EnumSet.of(ADMIN_WITHOUT_CODE, ADMIN);
    }
    return EnumSet.of(ADMIN);
  }

  private static boolean isRefusal(Answer answer, Visitor visitor) {
    return Set.of(401, 403).contains(answer.status()) && visitor.refusal.equals(answer.code());
  }

  private Answer call(Visitor visitor, String address) {
    String[] parts = address.split(" ");
    return as(visitor).call(parts[0], parts[1].replaceAll("\\{[^}]+}", "1"));
  }

  /** With a new session each time, because some addresses end it. */
  private Browser as(Visitor visitor) {
    return switch (visitor) {
      case STRANGER -> browser();
      case SHOPPER -> browser().with(sessions.start(shopper, null, false).value());
      case ADMIN_WITHOUT_CODE -> browser().with(sessions.start(admin, null, false).value());
      case ADMIN -> browser().with(sessions.start(admin, null, true).value());
    };
  }
}
