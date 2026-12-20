package com.polluxkart.notification.internal;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts the emails that wait in the database. Somebody who can read the database, or a copy of it,
 * could otherwise ask for a new password for any account, and take the link from here.
 *
 * <p>It uses AES-256-GCM, which also notices a change. Each text is tied to the key of its email, so
 * somebody who can write to the database cannot give one shopper's link to another.
 */
public final class ContentKey {

  private static final String METHOD = "AES/GCM/NoPadding";
  private static final int SHORTEST = 32;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecureRandom random = new SecureRandom();
  private final SecretKey key;

  public ContentKey(String secret) {
    if (secret == null || secret.strip().length() < SHORTEST) {
      throw new IllegalArgumentException("a key needs at least " + SHORTEST + " characters");
    }
    try {
      byte[] bytes =
          MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
      key = new SecretKeySpec(bytes, "AES");
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  byte[] encrypt(String text, String belongsTo) {
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(nonce);
    try {
      byte[] encrypted =
          cipher(Cipher.ENCRYPT_MODE, nonce, belongsTo)
              .doFinal(text.getBytes(StandardCharsets.UTF_8));
      return ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Fails when the text was written with another key, was changed, or belongs to something else. */
  String decrypt(byte[] content, String belongsTo) throws GeneralSecurityException {
    byte[] nonce = new byte[NONCE_BYTES];
    byte[] encrypted = new byte[content.length - NONCE_BYTES];
    ByteBuffer.wrap(content).get(nonce).get(encrypted);
    return new String(
        cipher(Cipher.DECRYPT_MODE, nonce, belongsTo).doFinal(encrypted), StandardCharsets.UTF_8);
  }

  private Cipher cipher(int mode, byte[] nonce, String belongsTo) throws GeneralSecurityException {
    var cipher = Cipher.getInstance(METHOD);
    cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
    cipher.updateAAD(belongsTo.getBytes(StandardCharsets.UTF_8));
    return cipher;
  }

  @Override
  public String toString() {
    return "[secret]";
  }
}
