package com.polluxkart.cart.internal;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import org.jspecify.annotations.Nullable;

/**
 * What the browser of a guest sends to show which cart is theirs: 32 random bytes. Whoever has it has the cart, so
 * we keep only its hash, and it prints as a mask. A fast hash is enough, because such a number cannot be guessed.
 */
public record CartToken(Secret secret) {

  private static final SecureRandom RANDOM = new SecureRandom();

  /** Always a new one, never one that a browser sent, so nobody can choose the token of another cart. */
  static CartToken create() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return new CartToken(new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)));
  }

  /** What the cookie holds, or nothing when it is empty. */
  public static @Nullable CartToken of(@Nullable String cookie) {
    return cookie == null || cookie.isBlank() ? null : new CartToken(new Secret(cookie));
  }

  public String value() {
    return secret.reveal();
  }

  byte[] hash() {
    try {
      return MessageDigest.getInstance("SHA-256")
          .digest(secret.reveal().getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has SHA-256", e);
    }
  }
}
