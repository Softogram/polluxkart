package com.polluxkart;

import com.polluxkart.identity.api.ConfirmDeletion;
import com.polluxkart.identity.api.DeletionProof;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.order.api.UnfinishedOrder;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

/** The end of the signed-in shopper's own account (#167). The address takes no id, so nobody reaches another's. */
@RestController
@RequestMapping("/api/v1/me/deletion")
class AccountDeletionController {

  private final AccountDeletions deletions;

  AccountDeletionController(AccountDeletions deletions) {
    this.deletions = deletions;
  }

  @GetMapping
  View lookAtMyDeletion(@AuthenticationPrincipal UserId user, HttpServletRequest request) {
    AccountDeletions.Outlook outlook = deletions.outlookFor(user, sessionOf(request));
    return new View(outlook.confirmWith(), outlook.orders().stream().map(View.Order::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteMyAccount(
      @AuthenticationPrincipal UserId user,
      @Valid @RequestBody Confirmation confirmation,
      HttpServletRequest request,
      HttpServletResponse response) {
    deletions.delete(new ConfirmDeletion(user, sessionOf(request), confirmation.currentPassword()));
    // The session is gone from the database. This only tidies the browser up, as signing out does.
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(SessionToken.COOKIE, "")
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path("/")
            .maxAge(Duration.ZERO)
            .build()
            .toString());
  }

  /** Of somebody who is signed in, so it is always there. */
  private static SessionToken sessionOf(HttpServletRequest request) {
    return new SessionToken(WebUtils.getCookie(request, SessionToken.COOKIE).getValue());
  }

  /** @param confirmWith how the shopper shows that it is they */
  record View(DeletionProof confirmWith, List<Order> orders) {

    /** An order that stands in the way. */
    record Order(String number, UnfinishedOrder.Reason reason) {

      static Order of(UnfinishedOrder order) {
        return new Order(order.number(), order.reason());
      }
    }
  }

  /** @param currentPassword null when the account has none */
  record Confirmation(@Nullable @Size(max = 128) String currentPassword) {

    @Override
    public String toString() {
      return "[confirmation]";
    }
  }
}
