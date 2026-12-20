package com.polluxkart.identity.internal;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The six-digit codes of an authenticator app, as RFC 6238 describes them. The app and the shop know the
 * same key. Both mix it with the time, in steps of 30 seconds, and so both get the same code.
 */
final class AppCodes {

  /** The length that the standard advises. Every app takes it. */
  private static final int KEY_BYTES = 20;

  private static final int STEP_SECONDS = 30;

  /** A phone's clock is a little off, and typing takes a moment. */
  private static final int STEPS_OFF = 1;

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

  private AppCodes() {}

  static byte[] newKey() {
    byte[] key = new byte[KEY_BYTES];
    RANDOM.nextBytes(key);
    return key;
  }

  /** Which step this code belongs to, or nothing when it is wrong or too old. */
  static OptionalLong stepOf(String code, byte[] key, Instant now) {
    long current = now.getEpochSecond() / STEP_SECONDS;
    OptionalLong found = OptionalLong.empty();
    for (long step = current - STEPS_OFF; step <= current + STEPS_OFF; step++) {
      // Takes as long for a wrong digit at the start as for one at the end.
      if (MessageDigest.isEqual(bytes(code), bytes(codeAt(step, key)))) {
        found = OptionalLong.of(step);
      }
    }
    return found;
  }

  static String codeAt(long step, byte[] key) {
    byte[] hash;
    try {
      // The only method that every app knows. Its known weakness does not matter here.
      var mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(key, "HmacSHA1"));
      hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
    int start = hash[hash.length - 1] & 0xf;
    int number = ByteBuffer.wrap(hash, start, Integer.BYTES).getInt() & 0x7fffffff;
    return String.format(Locale.ROOT, "%06d", number % 1_000_000);
  }

  /** The key as an app reads it, or as somebody types it: without letters that look like numbers. */
  static String readable(byte[] key) {
    var text = new StringBuilder();
    int bits = 0;
    int waiting = 0;
    for (byte part : key) {
      bits = bits << 8 | part & 0xff;
      waiting += 8;
      while (waiting >= 5) {
        waiting -= 5;
        text.append(BASE32.charAt(bits >> waiting & 31));
      }
    }
    if (waiting > 0) {
      text.append(BASE32.charAt(bits << 5 - waiting & 31));
    }
    return text.toString();
  }

  private static byte[] bytes(String code) {
    return code.getBytes(StandardCharsets.UTF_8);
  }
}
