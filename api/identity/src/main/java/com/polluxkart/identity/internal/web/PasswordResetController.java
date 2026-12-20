package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.ForgottenPasswords;
import com.polluxkart.identity.internal.Passwords;
import com.polluxkart.identity.internal.Token;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PasswordResetController {

  private final ForgottenPasswords passwords;

  PasswordResetController(ForgottenPasswords passwords) {
    this.passwords = passwords;
  }

  @PostMapping("/api/v1/auth/password-reset/request")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void askForPasswordReset(@Valid @RequestBody Request form) {
    passwords.ask(new EmailAddress(form.email()));
  }

  /** It signs nobody in: for an admin, the password is only the first of two steps. */
  @PostMapping("/api/v1/auth/password-reset/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void resetPassword(@Valid @RequestBody NewPassword form) {
    passwords.choose(new Token(new Secret(form.token())), new Secret(form.password()));
  }

  record Request(
      @NotNull @Size(max = EmailAddress.LONGEST) @Pattern(regexp = EmailAddress.FORM)
          String email) {

    @Override
    public String toString() {
      return "Request";
    }
  }

  record NewPassword(
      @NotBlank @Size(max = 100) String token,
      @NotBlank @Size(min = Passwords.SHORTEST, max = Passwords.LONGEST) String password) {

    @Override
    public String toString() {
      return "NewPassword";
    }
  }
}
