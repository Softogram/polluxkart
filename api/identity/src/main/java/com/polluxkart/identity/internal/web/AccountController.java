package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.Accounts;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AccountController {

  private final Accounts accounts;

  AccountController(Accounts accounts) {
    this.accounts = accounts;
  }

  @GetMapping("/api/v1/me")
  View readAccount(@AuthenticationPrincipal UserId user) {
    var profile = accounts.profile(user);
    return new View(
        profile.email().value(), profile.name(), profile.role(), profile.hasPassword());
  }

  /** Without a name, or with an empty one, we forget it. */
  @PutMapping("/api/v1/me/name")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeName(@AuthenticationPrincipal UserId user, @Valid @RequestBody NewName form) {
    accounts.rename(user, form.name());
  }

  record View(String email, @Nullable String name, Role role, boolean hasPassword) {}

  record NewName(@Nullable @Size(max = 100) String name) {

    NewName {
      name = Tidy.text(name);
    }

    @Override
    public String toString() {
      return "NewName";
    }
  }
}
