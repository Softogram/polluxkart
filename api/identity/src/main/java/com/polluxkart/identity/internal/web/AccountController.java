package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.Accounts;
import com.polluxkart.shared.UserId;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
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
    return new View(profile.email().value(), profile.role(), profile.hasPassword());
  }

  record View(String email, Role role, boolean hasPassword) {}
}
