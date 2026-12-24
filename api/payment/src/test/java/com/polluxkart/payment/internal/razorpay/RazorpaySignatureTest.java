package com.polluxkart.payment.internal.razorpay;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Secret;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The check of a signature, against the examples that Razorpay publishes in the documentation and the tests of its
 * libraries: of a payment's report (#139) and of a webhook (#140). Their secrets are made up by Razorpay and open
 * nothing. The ids are those of the test plans, docs/design/test/issue-139-verify-payment.md and
 * issue-140-razorpay-webhooks.md.
 */
class RazorpaySignatureTest {

  private static final String ORDER = "order_IEIaMR65cu6nz3";
  private static final String PAYMENT = "pay_IH4NVgf4Dreq1l";
  private static final String PUBLISHED_KEY = "EnLs21M47BllR3X8PSFtjtbd";
  private static final String SIGNATURE = "0d4e745a1838664ad6c9c9902212a32d627d68e917290b0ad5f08ff4561bc50f";

  /** The webhook of razorpay-node's tests, test/utils/razorpay-utils.spec.js. */
  private static final String WEBHOOK = "{\"a\":1,\"b\":2,\"c\":{\"d\":3}}";

  private static final String WEBHOOK_SECRET = "123456";
  private static final String WEBHOOK_SIGNATURE = "2fe04e22977002e6c7cb553adab8b460cb9e2a4970d5953cb27a8472752e3bbc";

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

  /** S1 of #140: a webhook is signed over its bytes, as Razorpay's example shows. */
  @Test
  void theWebhookOfRazorpayFits() {
    assertThat(fits(WEBHOOK_SECRET, WEBHOOK, WEBHOOK_SIGNATURE)).isTrue();
  }

  /** S2 of #140: each byte changed in turn, one byte more or less, and nothing fits. */
  @Test
  void aWebhookWithAnotherByteNeverFits() {
    byte[] body = WEBHOOK.getBytes(StandardCharsets.UTF_8);
    for (int at = 0; at < body.length; at++) {
      byte[] changed = body.clone();
      changed[at] ^= 0x01;
      assertThat(RazorpaySignature.fits(new Secret(WEBHOOK_SECRET), changed, WEBHOOK_SIGNATURE)).as("byte %d", at).isFalse();
    }
    assertThat(fits(WEBHOOK_SECRET, WEBHOOK + " ", WEBHOOK_SIGNATURE)).isFalse();
    assertThat(fits(WEBHOOK_SECRET, WEBHOOK + "\n", WEBHOOK_SIGNATURE)).isFalse();
    assertThat(fits(WEBHOOK_SECRET, WEBHOOK.substring(1), WEBHOOK_SIGNATURE)).isFalse();
  }

  /** S3 of #140: the same JSON, written again, is other bytes. So the shop checks the bytes as they came. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"b\":2,\"a\":1,\"c\":{\"d\":3}}",
        "{\"a\": 1, \"b\": 2, \"c\": {\"d\": 3}}",
        "{\n  \"a\" : 1,\n  \"b\" : 2,\n  \"c\" : {\n    \"d\" : 3\n  }\n}",
        "{\"a\":1.0,\"b\":2,\"c\":{\"d\":3}}",
        "{\"\\u0061\":1,\"b\":2,\"c\":{\"d\":3}}"
      })
  void theSameJsonWrittenAgainNeverFits(String again) {
    assertThat(fits(WEBHOOK_SECRET, again, WEBHOOK_SIGNATURE)).isFalse();
  }

  /** S4 of #140: a secret that is one character off. */
  @ParameterizedTest
  @ValueSource(strings = {"123457", "12345", "1234567", " 123456"})
  void anotherSecretNeverFits(String secret) {
    assertThat(fits(secret, WEBHOOK, WEBHOOK_SIGNATURE)).isFalse();
  }

  private static boolean fits(String secret, String message, String signature) {
    return RazorpaySignature.fits(new Secret(secret), message.getBytes(StandardCharsets.UTF_8), signature);
  }
}
