package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.AdminCodes;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The second step of signing in, for admins only. */
@RestController
class AdminCodeController {

  private final AdminCodes codes;
  private final SessionCookies cookies;

  AdminCodeController(AdminCodes codes, SessionCookies cookies) {
    this.codes = codes;
    this.cookies = cookies;
  }

  @GetMapping("/api/v1/me/authenticator")
  Authenticator readAuthenticator(@AuthenticationPrincipal UserId admin) {
    return new Authenticator(codes.hasApp(admin));
  }

  @PostMapping("/api/v1/me/authenticator")
  @ResponseStatus(HttpStatus.CREATED)
  NewAuthenticator beginAuthenticator(
      @AuthenticationPrincipal UserId admin, HttpServletRequest request) {
    var app = codes.begin(admin, request.getServerName());
    return new NewAuthenticator(app.key(), app.address());
  }

  @PostMapping("/api/v1/auth/code")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void enterCode(
      @Valid @RequestBody EnteredCode form,
      @AuthenticationPrincipal UserId admin,
      HttpServletRequest request,
      HttpServletResponse response) {
    codes.enter(admin, form.code());
    cookies.signInWithCode(admin, request, response);
  }

  record Authenticator(boolean setUp) {}

  record NewAuthenticator(String key, String address) {

    @Override
    public String toString() {
      return "NewAuthenticator";
    }
  }

  record EnteredCode(@NotNull @Pattern(regexp = "[0-9]{6}") String code) {

    @Override
    public String toString() {
      return "EnteredCode";
    }
  }
}
