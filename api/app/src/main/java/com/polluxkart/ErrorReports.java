package com.polluxkart;

import com.polluxkart.ErrorReport.Source;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Takes reports of errors, and sends them to Sentry one after another on a thread of its own (#178). Whoever has an
 * error to report never waits, whatever Sentry does: when too many reports wait already, the new one is dropped. The
 * logs have every error anyway.
 *
 * <p>The free plan takes 5,000 reports a month, and there is no other plan (owner decision, 2026-12-22). One failure
 * that hits every shopper must not use them up in an hour, so the same failure is reported once an hour. A budget for
 * each day then keeps a month below the limit. The website has its own, because anybody can send us a made-up report of
 * a browser, and must not be able to silence the API.
 */
@Component
@EnableConfigurationProperties(SentrySettings.class)
class ErrorReports implements DisposableBean {

  static final Limit SAME_FAILURE = new Limit("same_failure_reported", 1, Duration.ofHours(1));
  static final Limit OF_THE_API = new Limit("errors_of_the_api_reported", 100, Duration.ofDays(1));
  static final Limit OF_THE_WEBSITE = new Limit("errors_of_the_website_reported", 50, Duration.ofDays(1));

  /** How many reports wait at most. One takes a few kilobytes. */
  static final int MOST_WAITING = 100;

  /** How long a stop of the program waits for reports that are on their way. */
  private static final Duration LAST_ONES = Duration.ofSeconds(5);

  private final RateLimiter limits;
  /** None when nothing is sent. */
  private final @Nullable SentryGateway sentry;
  private final ThreadPoolExecutor sender;

  ErrorReports(
      SentrySettings settings,
      RateLimiter limits,
      Clock clock,
      // Empty when it is missing. Whoever needs it to start says so, and in better words.
      @Value("${polluxkart.site.public-url:}") String site) {
    this.limits = limits;
    this.sentry = settings.send() ? new SentryGateway(settings, site, clock) : null;
    this.sender =
        new ThreadPoolExecutor(
            1,
            1,
            0,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(MOST_WAITING),
            Thread.ofPlatform().name("error-reports").daemon().factory(),
            new ThreadPoolExecutor.DiscardPolicy());
  }

  boolean isOn() {
    return sentry != null;
  }

  /** Never waits and never fails. */
  void send(ErrorReport report) {
    if (sentry != null
        && limits.allows(SAME_FAILURE, report.failure())
        && limits.allows(report.source() == Source.API ? OF_THE_API : OF_THE_WEBSITE, "everybody")) {
      sender.execute(() -> sentry.send(report));
    }
  }

  @Override
  public void destroy() throws InterruptedException {
    sender.shutdown();
    if (!sender.awaitTermination(LAST_ONES.toSeconds(), TimeUnit.SECONDS)) {
      sender.shutdownNow();
      // It ends at once now, and nothing of it runs on after the stop.
      sender.awaitTermination(1, TimeUnit.SECONDS);
    }
    if (sentry != null) {
      sentry.close();
    }
  }
}
