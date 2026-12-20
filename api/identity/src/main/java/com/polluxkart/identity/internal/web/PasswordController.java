package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.PasswordChanges;
import com.polluxkart.identity.internal.Passwords;
import com.polluxkart.identity.internal.Token;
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
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PasswordController {

  private final PasswordChanges passwords;
  private final SessionCookies cookies;

  PasswordController(PasswordChanges passwords, SessionCookies cookies) {
    this.passwords = passwords;
    this.cookies = cookies;
  }

  @PostMapping("/api/v1/auth/password-reset/request")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void askForPasswordReset(@Valid @RequestBody Forgotten form) {
    passwords.askForLink(new EmailAddress(form.email()));
  }

  /** It signs nobody in: for an admin, the password is only the first of two steps. */
  @PostMapping("/api/v1/auth/password-reset/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void resetPassword(@Valid @RequestBody Reset form) {
    passwords.changeWithLink(new Token(new Secret(form.token())), new Secret(form.password()));
  }

  /** This device stays signed in, with a new session. */
  @PostMapping("/api/v1/me/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changePassword(
      @AuthenticationPrincipal UserId user,
      @Valid @RequestBody Change form,
      HttpServletRequest request,
      HttpServletResponse response) {
    passwords.change(user, new Secret(form.currentPassword()), new Secret(form.password()));
    cookies.signIn(user, request, response);
  }

  record Forgotten(
      @NotNull @Size(max = EmailAddress.LONGEST) @Pattern(regexp = EmailAddress.FORM)
          String email) {

    @Override
    public String toString() {
      return "Forgotten";
    }
  }

  record Reset(
      @NotBlank @Size(max = 100) String token,
      @NotBlank @Size(min = Passwords.SHORTEST, max = Passwords.LONGEST) String password) {

    @Override
    public String toString() {
      return "Reset";
    }
  }

  record Change(
      @NotBlank @Size(max = Passwords.LONGEST) String currentPassword,
      @NotBlank @Size(min = Passwords.SHORTEST, max = Passwords.LONGEST) String password) {

    @Override
    public String toString() {
      return "Change";
    }
  }
}
