package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EncryptionKeyTest {

  private static final String SECRET = "made-up-key-of-more-than-32-characters";
  private static final byte[] LINK =
      "https://shop.test/verify-email?token=₹-secret".getBytes(StandardCharsets.UTF_8);

  private final EncryptionKey key = new EncryptionKey(SECRET);

  @Test
  void whatItEncryptsItCanReadAgainAlsoAfterARestart() throws GeneralSecurityException {
    byte[] content = key.encrypt(LINK, "identity.confirm_address/1");

    assertThat(new EncryptionKey(SECRET).decrypt(content, "identity.confirm_address/1"))
        .isEqualTo(LINK);
  }

  @Test
  void nothingOfTheTextCanBeSeenAndTheSameTextNeverLooksTheSame() {
    byte[] once = key.encrypt(LINK, "identity.confirm_address/1");
    byte[] twice = key.encrypt(LINK, "identity.confirm_address/1");

    assertThat(new String(once, StandardCharsets.ISO_8859_1)).doesNotContain("shop.test", "token");
    assertThat(once).isNotEqualTo(twice);
  }

  @Test
  void refusesAnotherKeyAChangedByteAndAnotherEmail() {
    byte[] content = key.encrypt(LINK, "identity.confirm_address/1");
    byte[] changed = content.clone();
    changed[changed.length / 2] ^= 1;

    assertThatThrownBy(
            () ->
                new EncryptionKey(SECRET.replace("made", "Made"))
                    .decrypt(content, "identity.confirm_address/1"))
        .isInstanceOf(GeneralSecurityException.class);
    assertThatThrownBy(() -> key.decrypt(changed, "identity.confirm_address/1"))
        .isInstanceOf(GeneralSecurityException.class);
    assertThatThrownBy(() -> key.decrypt(content, "identity.confirm_address/2"))
        .isInstanceOf(GeneralSecurityException.class);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "only-31-characters-which-is-few", "                                  "})
  void aKeyThatCouldBeGuessedIsRefusedAndNotRepeated(String secret) {
    assertThatThrownBy(() -> new EncryptionKey(secret))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("a key needs at least 32 characters");
  }

  @Test
  void printsAMask() {
    assertThat(key).hasToString("[secret]");
  }
}
