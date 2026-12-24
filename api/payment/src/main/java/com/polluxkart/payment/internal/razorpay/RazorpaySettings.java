package com.polluxkart.payment.internal.razorpay;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The shop's keys at Razorpay, and where Razorpay answers. Both secrets print as a mask, so neither these settings
 * nor a log line can show them.
 *
 * <p>The mode says whether real money moves. A live shop refuses a test key, such as the stand-in's, and every
 * other address than Razorpay's; any other shop refuses a live key. Two rules look at two settings at once, so they
 * are written as {@code isKeyId} and {@code isAddress}: the validator reports such a method under the name of the
 * setting that it reads, and the refusal then names the setting to change.
 *
 * @param mode {@code live} where real money moves, in production only, and {@code test} everywhere else
 * @param address Razorpay's API, {@code https://api.razorpay.com}, or a stand-in on this machine
 * @param keyId the shop's public key: {@code rzp_live_} or {@code rzp_test_} and 8 to 32 letters or digits
 * @param keySecret the shop's password at Razorpay, which never leaves the server
 * @param webhookSecret signs Razorpay's messages to the shop (#140): typed into Razorpay's dashboard when the
 *     webhook is made, and nowhere else but here
 * @param connectWithin the longest wait for a connection
 * @param answerWithin the longest wait for an answer, once connected
 */
@Validated
@ConfigurationProperties("polluxkart.razorpay")
public record RazorpaySettings(
    @NotNull @Pattern(regexp = "test|live", message = "must be test or live") String mode,
    @NotNull @Pattern(regexp = RazorpaySettings.ADDRESS, message = RazorpaySettings.ADDRESS_RULE) String address,
    @NotNull @Pattern(regexp = "rzp_(test|live)_[A-Za-z0-9]{8,32}", message = "is not a key id of Razorpay")
        String keyId,
    @NotNull Secret keySecret,
    @NotNull Secret webhookSecret,
    @NotNull Duration connectWithin,
    @NotNull Duration answerWithin) {

  /** Where Razorpay answers. A live shop asks nobody else. */
  public static final String RAZORPAY = "https://api.razorpay.com";

  static final String ADDRESS = "https://[a-z0-9.-]+(:[0-9]+)?|http://(localhost|127\\.0\\.0\\.1|razorpay)(:[0-9]+)?";

  /** The fewest characters of a webhook secret. */
  static final int LEAST_WEBHOOK_SECRET = 16;

  static final String ADDRESS_RULE = "must start with https://, except for a stand-in on your own machine";

  public boolean isLive() {
    return "live".equals(mode);
  }

  /** The key fits the mode: a live key for a live shop, and a test key for every other one. */
  @AssertTrue(message = "must begin with rzp_live_ when POLLUXKART_RAZORPAY_MODE is live, and with rzp_test_ otherwise")
  public boolean isKeyId() {
    return keyId == null || mode == null || keyId.startsWith(isLive() ? "rzp_live_" : "rzp_test_");
  }

  /** A live shop asks Razorpay itself, never a stand-in. */
  @AssertTrue(message = "must be " + RAZORPAY + " when POLLUXKART_RAZORPAY_MODE is live")
  public boolean isAddress() {
    return address == null || !isLive() || RAZORPAY.equals(address);
  }

  /**
   * Long enough that nobody guesses it, and not the key secret, so that one secret that leaks does not open both
   * doors.
   */
  @AssertTrue(
      message =
          "must have at least " + LEAST_WEBHOOK_SECRET + " characters and differ from POLLUXKART_RAZORPAY_KEY_SECRET")
  public boolean isWebhookSecret() {
    return webhookSecret == null
        || webhookSecret.reveal().length() >= LEAST_WEBHOOK_SECRET
            && (keySecret == null || !keySecret.reveal().equals(webhookSecret.reveal()));
  }

  @AssertTrue(message = "must be from 1 to 5 seconds")
  public boolean isConnectWithin() {
    return connectWithin == null || within(connectWithin, 5);
  }

  @AssertTrue(message = "must be from 1 to 20 seconds")
  public boolean isAnswerWithin() {
    return answerWithin == null || within(answerWithin, 20);
  }

  private static boolean within(Duration time, int seconds) {
    return time.compareTo(Duration.ofSeconds(1)) >= 0 && time.compareTo(Duration.ofSeconds(seconds)) <= 0;
  }
}
