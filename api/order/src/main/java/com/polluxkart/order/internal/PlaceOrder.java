package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * What a shopper asks for when they press "Place order": the same address and way to pay as the quote, and the total
 * that the page showed them.
 *
 * @param address one of the shopper's own saved addresses
 * @param expectedTotal the total of the quote that the shopper saw. The order is placed only at exactly this total
 */
public record PlaceOrder(UUID address, PaymentMethod paymentMethod, Money expectedTotal) {

  public PlaceOrder {
    Objects.requireNonNull(address, "address");
    Objects.requireNonNull(paymentMethod, "paymentMethod");
    Objects.requireNonNull(expectedTotal, "expectedTotal");
  }

  /**
   * The same 64 letters and digits for the same request, and others for any other, so that one idempotency key with
   * another request can be refused without keeping the request itself.
   */
  public String fingerprint() {
    String body = address + "\n" + paymentMethod.name() + "\n" + expectedTotal.paise();
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has SHA-256", e);
    }
  }
}
