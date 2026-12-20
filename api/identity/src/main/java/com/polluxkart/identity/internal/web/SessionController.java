package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.Accounts;
import com.polluxkart.identity.internal.Passwords;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

  private final Accounts accounts;
  private final SessionCookies cookies;

  SessionController(Accounts accounts, SessionCookies cookies) {
    this.accounts = accounts;
    this.cookies = cookies;
  }

  /**
   * For the header of the shop, which asks on every page. A stranger gets an answer too, because a refusal
   * would stand as an error in their browser's console. An admin who has not entered the code yet is not
   * signed in yet.
   */
  @GetMapping("/api/v1/auth/session")
  View readSession(@AuthenticationPrincipal @Nullable UserId user, HttpServletRequest request) {
    return user != null && Stream.of(Role.values()).map(Role::name).anyMatch(request::isUserInRole)
        ? new View(true, accounts.profile(user).name())
        : new View(false, null);
  }

  @PostMapping("/api/v1/auth/login")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void login(
      @Valid @RequestBody Credentials form,
      HttpServletRequest request,
      HttpServletResponse response) {
    var user = accounts.signIn(new EmailAddress(form.email()), new Secret(form.password()));
    cookies.signIn(user, request, response);
  }

  /** Open to everybody, so that a browser whose session is over already gets the same answer. */
  @PostMapping("/api/v1/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout(HttpServletRequest request, HttpServletResponse response) {
    cookies.signOut(request, response);
  }

  record View(boolean signedIn, @Nullable String name) {}

  record Credentials(
      @NotNull @Size(max = EmailAddress.LONGEST) @Pattern(regexp = EmailAddress.FORM) String email,
      @NotBlank @Size(max = Passwords.LONGEST) String password) {

    @Override
    public String toString() {
      return "Credentials";
    }
  }
}
