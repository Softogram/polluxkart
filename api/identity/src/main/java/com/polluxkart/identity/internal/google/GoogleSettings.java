package com.polluxkart.identity.internal.google;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The shop's registration at Google, and where Google answers. The four addresses are in application.yml,
 * and only a stand-in has others.
 *
 * @param signInPage where the shopper's browser goes
 * @param tokenAddress where we exchange the code that the browser brings back
 * @param keyAddress where Google publishes the keys that show that an answer is really its own
 * @param issuer the name that Google puts into its answers
 */
@Validated
@ConfigurationProperties("polluxkart.google")
public record GoogleSettings(
    @NotBlank String clientId,
    @NotNull Secret clientSecret,
    @NotNull @Pattern(regexp = GoogleSettings.ADDRESS, message = GoogleSettings.RULE) String signInPage,
    @NotNull @Pattern(regexp = GoogleSettings.ADDRESS, message = GoogleSettings.RULE)
        String tokenAddress,
    @NotNull @Pattern(regexp = GoogleSettings.ADDRESS, message = GoogleSettings.RULE) String keyAddress,
    @NotNull @Pattern(regexp = GoogleSettings.ADDRESS, message = GoogleSettings.RULE) String issuer) {

  static final String ADDRESS = "(https://[a-z0-9.-]+|http://(localhost|google))(:[0-9]+)?(/\\S*)?";

  static final String RULE = "must start with https://, except for a stand-in on your own machine";
}
