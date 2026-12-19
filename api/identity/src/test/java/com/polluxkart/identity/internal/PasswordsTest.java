package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordsTest {

  private static final EmailAddress PRIYA = new EmailAddress("Priya.Sharma@example.com");
  private static final Secret PASSWORD = new Secret("monsoon over Pune");

  private final Passwords passwords = new Passwords();

  @Test
  void aPasswordIsKeptInAFormThatNobodyCanRead() {
    String once = passwords.hash(PASSWORD);
    String twice = passwords.hash(PASSWORD);

    assertThat(once).startsWith("{argon2id}$argon2id$v=19$m=19456,t=2,p=1$").doesNotContain("Pune");
    assertThat(once).as("two shoppers with one password").isNotEqualTo(twice);
    assertThat(passwords.matches(PASSWORD, once)).isTrue();
    assertThat(passwords.matches(PASSWORD, twice)).isTrue();
    assertThat(passwords.matches(new Secret("Monsoon over Pune"), once)).isFalse();
  }

  /** Other ways to hash stop reading after 72 bytes, which is only 24 letters in Hindi. */
  @Test
  void aLongPasswordCountsToItsLastLetter() {
    String long1 = "बारिश".repeat(Passwords.LONGEST / 5);
    String long2 = long1.substring(0, long1.length() - 1) + "र";

    String hash = passwords.hash(new Secret(long1));

    assertThat(passwords.matches(new Secret(long1), hash)).isTrue();
    assertThat(passwords.matches(new Secret(long2), hash)).isFalse();
  }

  @Test
  void aPasswordWorksOnAnyKeyboard() {
    String oneCharacter = "caf\u00e9 in Pune";
    String twoCharacters = "cafe\u0301 in Pune";

    assertThat(passwords.matches(new Secret(twoCharacters), passwords.hash(new Secret(oneCharacter))))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "password", "Password1", "1234567890", "QWERTYUIOP", "iloveyou", "********",
        "priya.sharma@example.com", "PRIYA.SHARMA"
      })
  void whatEverybodyTriesFirstIsRefused(String easy) {
    assertThatThrownBy(() -> passwords.refuseIfEasyToGuess(new Secret(easy), PRIYA))
        .isInstanceOfSatisfying(
            ServiceException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.PASSWORD_TOO_COMMON);
              assertThat(e.getMessage()).doesNotContainIgnoringCase(easy);
            });
  }

  @ParameterizedTest
  @ValueSource(strings = {"monsoon over Pune", "priya.sharma likes mangoes", "बारिश और चाय"})
  void anythingElseIsFine(String password) {
    assertThatCode(() -> passwords.refuseIfEasyToGuess(new Secret(password), PRIYA))
        .doesNotThrowAnyException();
  }

  /** Each check takes 19 MB, so a flood of them would end the whole program. */
  @Test
  void onlyAFewAreCheckedAtOnce() {
    var slow = new CountsHowManyAtOnce();
    var busy = new Passwords(slow);

    try (var shoppers = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 40; i++) {
        shoppers.submit(() -> busy.hash(PASSWORD));
      }
    }

    assertThat(slow.done.get()).isEqualTo(40);
    assertThat(slow.most.get()).isEqualTo(Passwords.AT_ONCE);
  }

  private static final class CountsHowManyAtOnce implements PasswordEncoder {
    private final AtomicInteger now = new AtomicInteger();
    private final AtomicInteger most = new AtomicInteger();
    private final AtomicInteger done = new AtomicInteger();

    @Override
    public String encode(CharSequence password) {
      most.accumulateAndGet(now.incrementAndGet(), Math::max);
      try {
        Thread.sleep(5);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      } finally {
        now.decrementAndGet();
      }
      done.incrementAndGet();
      return "hash";
    }

    @Override
    public boolean matches(CharSequence password, String hash) {
      return false;
    }
  }
}
