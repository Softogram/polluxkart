package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.OurShop;

/** Who the emails come from, the way a shopper's inbox shows it. */
final class Sender {

  private Sender() {}

  static String of(EmailAddress address) {
    return OurShop.NAME + " <" + address.value() + ">";
  }
}
