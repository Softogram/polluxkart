package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.AccountsAdmin;
import com.polluxkart.identity.internal.AccountsAdmin.Account;
import com.polluxkart.identity.internal.AccountsAdmin.Search;
import com.polluxkart.identity.internal.AccountsAdmin.Status;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The accounts of shoppers and admins, for admins who help a shopper. Each answer names its fields one by
 * one: the first version took a field away from what the database held, and so sent every password.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
class AdminAccountController {

  private final AccountsAdmin accounts;

  AdminAccountController(AccountsAdmin accounts) {
    this.accounts = accounts;
  }

  /** @param text a part of the email address or of the name, in any letters */
  @GetMapping
  ListView searchAccountsAsAdmin(
      @RequestParam(required = false) @Nullable @Size(max = 200) String text,
      @RequestParam(required = false) @Nullable Role role,
      @RequestParam(required = false) @Nullable Status status,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    var found = accounts.search(new Search(Tidy.text(text), role, status), page, size);
    return new ListView(
        found.items().stream().map(Summary::of).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  @GetMapping("/{id}")
  View readAccountAsAdmin(@PathVariable UUID id) {
    return View.of(accounts.read(id));
  }

  /** Only of a shopper's account. Disabling signs them out everywhere at once. */
  @PutMapping("/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeAccountStatus(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @Valid @RequestBody StatusForm form) {
    accounts.changeStatus(admin, id, form.status());
  }

  record ListView(List<Summary> items, int page, int size, long totalItems, int totalPages) {}

  /** @param name the name that they gave, if any */
  record Summary(
      UUID id, String email, @Nullable String name, Role role, Status status, Instant joinedAt) {

    static Summary of(Account account) {
      return new Summary(
          account.id(),
          account.email(),
          account.name(),
          account.role(),
          account.status(),
          account.joinedAt());
    }
  }

  /**
   * @param signsInWithPassword false for somebody who only ever signed in with Google
   * @param authenticatorSetUp whether an admin's app for codes is set up. Always false for a shopper
   */
  record View(
      UUID id,
      String email,
      @Nullable String name,
      Role role,
      Status status,
      Instant joinedAt,
      boolean signsInWithPassword,
      boolean signsInWithGoogle,
      boolean authenticatorSetUp) {

    static View of(Account account) {
      return new View(
          account.id(),
          account.email(),
          account.name(),
          account.role(),
          account.status(),
          account.joinedAt(),
          account.hasPassword(),
          account.hasGoogle(),
          account.hasAuthenticator());
    }
  }

  record StatusForm(@NotNull Status status) {}
}
