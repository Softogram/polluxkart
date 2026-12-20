package com.polluxkart.identity.internal;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The secret part of a link in an email: 32 random bytes. We keep only its hash, so nobody who reads the
 * database can build the link. A fast hash is enough, because such a number cannot be guessed.
 */
public record LinkToken(Secret secret) {

  private static final SecureRandom RANDOM = new SecureRandom();

  static LinkToken create() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return new LinkToken(new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)));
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
