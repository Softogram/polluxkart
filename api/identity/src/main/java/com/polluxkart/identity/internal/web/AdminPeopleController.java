package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.Accounts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who is who, for the pages of admins that say who did something, such as the history of the stock. */
@RestController
class AdminPeopleController {

  private final Accounts accounts;

  AdminPeopleController(Accounts accounts) {
    this.accounts = accounts;
  }

  /** Only those that exist. An account that was deleted is not in the list. */
  @GetMapping("/api/v1/admin/users/names")
  Names readNamesAsAdmin(@Valid Request request) {
    return new Names(
        accounts.namesOf(request.id()).entrySet().stream()
            .map(named -> new Name(named.getKey(), named.getValue()))
            .toList());
  }

  /** @param id of each account, at most 100 */
  record Request(@NotEmpty @Size(max = 100) List<@NotNull UUID> id) {

    Request {
      id = id == null ? List.of() : id;
    }
  }

  record Names(List<Name> items) {}

  /** @param name the name that they gave, or else their email address */
  record Name(UUID id, String name) {}
}
