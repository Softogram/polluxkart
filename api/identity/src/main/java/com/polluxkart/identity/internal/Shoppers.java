package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.identity.internal.persistence.Addresses;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
class Shoppers implements ShoppersApi {

  private final Users users;
  private final Addresses addresses;

  Shoppers(Users users, Addresses addresses) {
    this.users = users;
    this.addresses = addresses;
  }

  @Override
  public Contact contactOf(UserId user) {
    var account = users.account(user);
    return new Contact(account.email(), account.name());
  }

  @Override
  public @Nullable DeliveryAddress addressOf(UserId user, UUID address) {
    return addresses.find(user, address).orElse(null);
  }
}
