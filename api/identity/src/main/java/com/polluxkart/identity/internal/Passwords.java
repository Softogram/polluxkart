package com.polluxkart.identity.internal;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Keeps passwords in a form that nobody can read, and refuses those that are guessed first. */
@Component
public class Passwords {

  public static final int SHORTEST = 8;
  public static final int LONGEST = 128;

  private static final String COMMON = "/common-passwords.txt.gz";

  /** One check takes 19 MB of memory for a moment. Many at once would take all that the program has. */
  static final int AT_ONCE = 4;

  /**
   * Argon2id is slow on purpose, so that trying out a stolen list takes years. The numbers are OWASP's,
   * the usual guide to safe websites. The name is stored with each password, so that another way can
   * follow one day while the old passwords go on working.
   */
  static final PasswordEncoder ARGON2ID =
      new DelegatingPasswordEncoder(
          "argon2id", Map.of("argon2id", new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2)));

  private final Semaphore turns = new Semaphore(AT_ONCE);
  private final PasswordEncoder encoder;
  private final Set<String> common = readCommon();

  @Autowired
  Passwords() {
    this(ARGON2ID);
  }

  Passwords(PasswordEncoder encoder) {
    this.encoder = encoder;
  }

  /** The list holds only passwords that are long enough, in small letters. */
  void refuseIfEasyToGuess(Secret password, EmailAddress email) {
    String small = password.reveal().toLowerCase(Locale.ROOT);
    String address = email.value().toLowerCase(Locale.ROOT);
    if (common.contains(small)
        || small.equals(address)
        || small.equals(address.substring(0, address.indexOf('@')))) {
      throw new ServiceException(
          IdentityErrorCode.PASSWORD_TOO_COMMON, "on the list of common ones, or the address itself");
    }
  }

  String hash(Secret password) {
    return inTurn(() -> encoder.encode(oneForm(password)));
  }

  /** Without a hash, the account has no password, and none is right. */
  boolean matches(Secret password, @Nullable String hash) {
    return inTurn(() -> encoder.matches(oneForm(password), hash));
  }

  private <T> T inTurn(Supplier<T> work) {
    turns.acquireUninterruptibly();
    try {
      return work.get();
    } finally {
      turns.release();
    }
  }

  /** Two keyboards can write one Hindi letter, or an e with an accent, as different characters. */
  private static String oneForm(Secret password) {
    return Normalizer.normalize(password.reveal(), Normalizer.Form.NFC);
  }

  private static Set<String> readCommon() {
    try (var lines =
        new BufferedReader(
            new InputStreamReader(
                new GZIPInputStream(Passwords.class.getResourceAsStream(COMMON)),
                StandardCharsets.UTF_8))) {
      return lines.lines().collect(Collectors.toUnmodifiableSet());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
