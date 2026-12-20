package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.internal.persistence.Addresses;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Where a shopper wants their orders. One address is the default, as soon as there is any. */
@Service
public class AddressBook {

  /** Enough for a family and an office, and nobody can fill our database. */
  static final int AT_MOST = 20;

  private final Addresses addresses;
  private final Clock clock;

  AddressBook(Addresses addresses, Clock clock) {
    this.addresses = addresses;
    this.clock = clock;
  }

  /** The default one is the first. */
  public List<SavedAddress> of(UserId user) {
    return addresses.ofUser(user);
  }

  public UUID add(UserId user, DeliveryAddress address) {
    return addresses
        .add(user, address, AT_MOST, clock.instant())
        .orElseThrow(
            () ->
                new ServiceException(
                    IdentityErrorCode.TOO_MANY_ADDRESSES,
                    "user " + user.value() + " has " + AT_MOST + " addresses"));
  }

  public void change(UserId user, UUID id, DeliveryAddress address) {
    mustHaveWorked(addresses.change(user, id, address), user, id);
  }

  public void makeDefault(UserId user, UUID id) {
    mustHaveWorked(addresses.choose(user, id, clock.instant()), user, id);
  }

  public void delete(UserId user, UUID id) {
    mustHaveWorked(addresses.delete(user, id), user, id);
  }

  /** The answer is the same for an address of somebody else. Another one would tell that it exists. */
  private static void mustHaveWorked(boolean found, UserId user, UUID id) {
    if (!found) {
      throw new ServiceException(
          IdentityErrorCode.ADDRESS_NOT_FOUND, "user " + user.value() + " has no address " + id);
    }
  }
}
