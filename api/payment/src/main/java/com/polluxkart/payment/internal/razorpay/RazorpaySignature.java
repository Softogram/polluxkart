package com.polluxkart.payment.internal.razorpay;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * How Razorpay signs what it says: HMAC-SHA256 of the message with a secret that only Razorpay and the shop have, as 64
 * hexadecimal digits.
 */
final class RazorpaySignature {

  private static final String HMAC = "HmacSHA256";

  private RazorpaySignature() {}

  /**
   * Whether somebody with this secret signed exactly these bytes. The comparison takes the same time wherever the first
   * difference is, so that nobody can find a signature digit by digit.
   *
   * @param signature as it came from outside, in any form
   */
  static boolean fits(Secret secret, byte[] message, String signature) {
    byte[] right = HexFormat.of().formatHex(hmac(secret, message)).getBytes(StandardCharsets.US_ASCII);
    return MessageDigest.isEqual(right, signature.getBytes(StandardCharsets.UTF_8));
  }

  private static byte[] hmac(Secret secret, byte[] message) {
    try {
      Mac mac = Mac.getInstance(HMAC);
      mac.init(new SecretKeySpec(secret.reveal().getBytes(StandardCharsets.UTF_8), HMAC));
      return mac.doFinal(message);
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException("every Java has " + HMAC, impossible);
    }
  }
}
