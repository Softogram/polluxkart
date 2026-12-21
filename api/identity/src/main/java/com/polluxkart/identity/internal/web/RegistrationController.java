package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.Token;
import com.polluxkart.identity.internal.NewAccounts;
import com.polluxkart.identity.internal.Passwords;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RegistrationController {

  private final NewAccounts accounts;
  private final SessionCookies cookies;

  RegistrationController(NewAccounts accounts, SessionCookies cookies) {
    this.accounts = accounts;
    this.cookies = cookies;
  }

  @PostMapping("/api/v1/auth/register")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void register(@Valid @RequestBody NewAccount form) {
    accounts.ask(
        new EmailAddress(form.email()),
        new Secret(form.password()),
        Boolean.TRUE.equals(form.marketingEmails()));
  }

  @PostMapping("/api/v1/auth/verify-email")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void verifyEmail(
      @Valid @RequestBody Confirmation form,
      HttpServletRequest request,
      HttpServletResponse response) {
    var user = accounts.confirm(new Token(new Secret(form.token())), new Secret(form.password()));
    // They have just entered their password, and need not do it once more.
    cookies.signIn(user, request, response);
  }

  /**
   * @param acceptsTerms the form says that its sender agrees to the terms and the privacy policy. The shop
   *     never writes down an agreement that the request did not state
   * @param marketingEmails true only when the box for offers and news was ticked. Nothing means no
   */
  record NewAccount(
      @NotNull @Size(max = EmailAddress.LONGEST) @Pattern(regexp = EmailAddress.FORM) String email,
      @NotBlank @Size(min = Passwords.SHORTEST, max = Passwords.LONGEST) String password,
      @NotNull @AssertTrue Boolean acceptsTerms,
      @Nullable Boolean marketingEmails) {

    @Override
    public String toString() {
      return "NewAccount";
    }
  }

  record Confirmation(
      @NotBlank @Size(max = 100) String token,
      @NotBlank @Size(max = Passwords.LONGEST) String password) {

    @Override
    public String toString() {
      return "Confirmation";
    }
  }
}
