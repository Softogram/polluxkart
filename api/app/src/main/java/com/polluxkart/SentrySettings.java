package com.polluxkart;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Whether reports of errors go to Sentry, and to which project there (#178). Only {@code send} is always needed: when
 * it is false, nothing is sent and the others are not read. When it is true, all of them must be right, or the
 * program refuses to start. Without that, a forgotten address would look the same as a shop in which nothing breaks.
 *
 * @param send true where reports are wanted, false on a developer's machine and in the checks
 * @param address the project's address, which Sentry calls its DSN. It must be in Sentry's EU region (owner decision,
 *     2026-12-22), which has {@code de} in its name
 * @param environment which copy of the shop this is: {@code local}, {@code staging} or {@code production}
 * @param commit the id of the commit that runs, so that a report leads to the exact code
 */
@Validated
@ConfigurationProperties("polluxkart.sentry")
record SentrySettings(
    @NotNull Boolean send,
    @Nullable String address,
    @Nullable String environment,
    @Nullable String commit) {

  private static final String LOCAL = "local";

  private static final Pattern EU =
      Pattern.compile("https://[0-9a-f]{32}@o[0-9]+\\.ingest\\.de\\.sentry\\.io/[0-9]+");

  private static final Pattern STAND_IN =
      Pattern.compile(
          "http://[0-9a-f]{32}@(localhost|127\\.0\\.0\\.1|host\\.docker\\.internal)(:[0-9]+)?/[0-9]+");

  private static final Pattern ENVIRONMENT = Pattern.compile(LOCAL + "|staging|production");

  private static final Pattern COMMIT = Pattern.compile("[0-9a-f]{40}");

  /** Never Sentry's other region, and a stand-in only on a developer's own machine. */
  @AssertTrue(
      message =
          "must look like https://<key>@o<number>.ingest.de.sentry.io/<number>, in Sentry's EU region, when"
              + " POLLUXKART_SENTRY_SEND is true")
  public boolean isAddress() {
    return isOff() || fits(EU, address) || LOCAL.equals(environment) && fits(STAND_IN, address);
  }

  @AssertTrue(message = "must be local, staging or production when POLLUXKART_SENTRY_SEND is true")
  public boolean isEnvironment() {
    return isOff() || fits(ENVIRONMENT, environment);
  }

  @AssertTrue(message = "must be the whole id of a commit, 40 characters, when POLLUXKART_SENTRY_SEND is true")
  public boolean isCommit() {
    return isOff() || fits(COMMIT, commit);
  }

  private boolean isOff() {
    return !Boolean.TRUE.equals(send);
  }

  /** What Sentry knows our project by. It lets somebody send reports in our name, and read none. */
  String key() {
    return URI.create(address).getUserInfo();
  }

  /** Where the project takes reports. */
  URI inbox() {
    URI project = URI.create(address);
    return URI.create(
        project.getScheme()
            + "://"
            + project.getRawAuthority().substring(key().length() + 1)
            + "/api"
            + project.getPath()
            + "/envelope/");
  }

  /** Without the address, which has the key in it. */
  @Override
  public String toString() {
    return "SentrySettings[send=%s, environment=%s, commit=%s]".formatted(send, environment, commit);
  }

  private static boolean fits(Pattern form, @Nullable String value) {
    return value != null && form.matcher(value).matches();
  }
}
