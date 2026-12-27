package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.identity.internal.persistence.Addresses;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class Shoppers implements ShoppersApi {

  private static final Logger LOG = LoggerFactory.getLogger(Shoppers.class);

  private final Users users;
  private final Addresses addresses;

  Shoppers(Users users, Addresses addresses) {
    this.users = users;
    this.addresses = addresses;
  }

  @Override
  public @Nullable Contact contactOf(UserId user) {
    Account account = users.findAccount(user).orElse(null);
    if (account == null) {
      LOG.atInfo()
          .addKeyValue("event", "shopper_is_gone")
          .addKeyValue("userId", user.value())
          .log("nobody can be reached, because the account is deleted");
      return null;
    }
    return new Contact(account.email(), account.name());
  }

  @Override
  public @Nullable DeliveryAddress addressOf(UserId user, UUID address) {
    return addresses.find(user, address).orElse(null);
  }
}
