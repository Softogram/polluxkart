package com.polluxkart.payment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The tests' own check of a Razorpay signature, written from Razorpay's documentation with Java's
 * cryptography only, so that it shares no code with the stand-in that it checks.
 */
final class Hmac {

  private Hmac() {}

  /** HMAC-SHA256 of the bytes with the secret, as hexadecimal text. */
  static String of(String secret, byte[] message) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(message));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  static String of(String secret, String message) {
    return of(secret, message.getBytes(StandardCharsets.UTF_8));
  }

  /** In constant time, as the shop must compare. */
  static boolean verifies(String secret, byte[] message, String signature) {
    return MessageDigest.isEqual(
        of(secret, message).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
  }
}
