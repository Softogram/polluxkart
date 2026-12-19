package com.polluxkart.identity.internal;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * A secret that we hand out, in a link or in the cookie of a session: 32 random bytes. We keep only its
 * hash, so nobody who reads the database can use it. A fast hash is enough, because such a number cannot
 * be guessed.
 */
public record Token(Secret secret) {

  private static final SecureRandom RANDOM = new SecureRandom();

  static Token create() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return new Token(new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)));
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
