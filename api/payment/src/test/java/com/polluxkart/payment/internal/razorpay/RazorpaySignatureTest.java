package com.polluxkart.payment.internal.razorpay;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The check of a signature, against the example that Razorpay publishes in the documentation of its libraries (#139). Its
 * secret is made up by Razorpay and opens nothing. The ids are those of the test plan,
 * docs/design/test/issue-139-verify-payment.md.
 */
class RazorpaySignatureTest {

  private static final String ORDER = "order_IEIaMR65cu6nz3";
  private static final String PAYMENT = "pay_IH4NVgf4Dreq1l";
  private static final String PUBLISHED_KEY = "EnLs21M47BllR3X8PSFtjtbd";
  private static final String SIGNATURE = "0d4e745a1838664ad6c9c9902212a32d627d68e917290b0ad5f08ff4561bc50f";

  /** U1 */
  @Test
  void theExampleOfRazorpayFits() {
    assertThat(fits(PUBLISHED_KEY, ORDER + "|" + PAYMENT, SIGNATURE)).isTrue();
  }

  /** U2: one other character, wherever it is, and nothing fits. */
  @Test
  void oneOtherCharacterNeverFits() {
    assertThat(fits(PUBLISHED_KEY, "order_IEIaMR65cu6nz4|" + PAYMENT, SIGNATURE)).isFalse();
    assertThat(fits(PUBLISHED_KEY, ORDER + "|pay_IH4NVgf4Dreq1m", SIGNATURE)).isFalse();
    assertThat(fits(PUBLISHED_KEY, ORDER + PAYMENT, SIGNATURE)).as("without the line between").isFalse();
    assertThat(fits("EnLs21M47BllR3X8PSFtjtbe", ORDER + "|" + PAYMENT, SIGNATURE)).isFalse();
    for (int at = 0; at < SIGNATURE.length(); at++) {
      char other = SIGNATURE.charAt(at) == 'a' ? 'b' : 'a';
      String changed = SIGNATURE.substring(0, at) + other + SIGNATURE.substring(at + 1);
      assertThat(fits(PUBLISHED_KEY, ORDER + "|" + PAYMENT, changed)).as("digit %d", at).isFalse();
    }
  }

  /** U3: what is no signature at all is refused, without an exception. */
  @ParameterizedTest
  @ValueSource(strings = {"", " ", "0d4e745a", SIGNATURE + "0", SIGNATURE + "\n", "रुपये", "null"})
  void whatIsNoSignatureNeverFits(String presented) {
    assertThat(fits(PUBLISHED_KEY, ORDER + "|" + PAYMENT, presented)).isFalse();
  }

  /** U3: Razorpay writes small letters. */
  @Test
  void capitalLettersNeverFit() {
    assertThat(fits(PUBLISHED_KEY, ORDER + "|" + PAYMENT, SIGNATURE.toUpperCase(Locale.ROOT))).isFalse();
  }

  private static boolean fits(String secret, String message, String signature) {
    return RazorpaySignature.fits(new Secret(secret), message.getBytes(StandardCharsets.UTF_8), signature);
  }
}
