package com.polluxkart;

import com.polluxkart.ErrorReport.Fact;
import com.polluxkart.ErrorReport.Failure;
import com.polluxkart.ErrorReport.Frame;
import com.polluxkart.ErrorReport.Source;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Hands a report to Sentry, in the form that Sentry calls an envelope. The only class that knows Sentry's words.
 *
 * <p>Sentry's own library is left out on purpose: it collects whatever its newest version finds useful, and we would
 * have to take that out again after every update. This sends an {@link ErrorReport} and cannot send more.
 *
 * <p>A report that does not arrive is not sent again. The error is in the logs, and most errors come back. A line about
 * it is a warning and never an error, or it would be reported too.
 */
class SentryGateway {

  private static final Logger LOG = LoggerFactory.getLogger(SentryGateway.class);
  private static final JsonMapper JSON = new JsonMapper();

  private static final Duration CONNECT_WITHIN = Duration.ofSeconds(2);
  static final Duration ANSWER_WITHIN = Duration.ofSeconds(5);

  /** How long to be quiet when Sentry wants no more reports and does not say until when, as its rules have it. */
  static final Duration PAUSE = Duration.ofSeconds(60);

  private static final String OURSELVES = "polluxkart-api/1.0.0";

  private final SentrySettings settings;
  private final String site;
  private final Clock clock;
  private final HttpClient http;
  private Instant quietUntil = Instant.MIN;

  /**
   * @param site the address of the website, where Sentry finds what the short code in a browser was made from
   */
  SentryGateway(SentrySettings settings, String site, Clock clock) {
    this.settings = settings;
    this.site = site;
    this.clock = clock;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_WITHIN)
            // Never to another address than the one in the settings, which is in the EU.
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  /** Takes at most {@link #ANSWER_WITHIN}, and never fails. */
  void send(ErrorReport report) {
    if (clock.instant().isBefore(quietUntil)) {
      return;
    }
    try {
      HttpResponse<Void> answer = answerTo(envelope(report));
      if (answer.statusCode() == HttpStatus.TOO_MANY_REQUESTS.value()) {
        quietUntil = clock.instant().plus(pauseIn(answer));
      }
      if (answer.statusCode() != HttpStatus.OK.value()) {
        notSent("sentry answered " + answer.statusCode());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException e) {
      notSent(e.getCause().getClass().getSimpleName());
    } catch (TimeoutException | RuntimeException e) {
      notSent(e.getClass().getSimpleName());
    }
  }

  void close() {
    http.shutdownNow();
  }

  /** The time limit is for the whole answer. The one of the request itself ends with the first line of it. */
  private HttpResponse<Void> answerTo(byte[] envelope)
      throws InterruptedException, ExecutionException, TimeoutException {
    var answer =
        http.sendAsync(
            HttpRequest.newBuilder(settings.inbox())
                .header("Content-Type", "application/x-sentry-envelope")
                .header("User-Agent", OURSELVES)
                .header(
                    "X-Sentry-Auth",
                    "Sentry sentry_version=7, sentry_client=%s, sentry_key=%s".formatted(OURSELVES, settings.key()))
                .POST(BodyPublishers.ofByteArray(envelope))
                .build(),
            BodyHandlers.discarding());
    try {
      return answer.get(ANSWER_WITHIN.toMillis(), TimeUnit.MILLISECONDS);
    } finally {
      answer.cancel(true);
    }
  }

  private static Duration pauseIn(HttpResponse<Void> answer) {
    return answer
        .headers()
        .firstValue("Retry-After")
        .filter(seconds -> seconds.matches("[0-9]{1,7}"))
        .map(seconds -> Duration.ofSeconds(Long.parseLong(seconds)))
        .orElse(PAUSE);
  }

  private static void notSent(String reason) {
    LOG.atWarn()
        .addKeyValue("event", "error_report_not_sent")
        .addKeyValue("reason", reason)
        .log("error report not sent");
  }

  /** Three lines: about the envelope, about what is in it, and the report. */
  private byte[] envelope(ErrorReport report) {
    String id = UUID.randomUUID().toString().replace("-", "");
    byte[] event = JSON.writeValueAsBytes(event(id, report));
    String start =
        JSON.writeValueAsString(Map.of("event_id", id))
            + "\n"
            + JSON.writeValueAsString(Map.of("type", "event", "length", event.length))
            + "\n";
    byte[] head = start.getBytes(StandardCharsets.UTF_8);
    var whole = new byte[head.length + event.length + 1];
    System.arraycopy(head, 0, whole, 0, head.length);
    System.arraycopy(event, 0, whole, head.length, event.length);
    whole[whole.length - 1] = '\n';
    return whole;
  }

  private Map<String, Object> event(String id, ErrorReport report) {
    var event = new LinkedHashMap<String, Object>();
    event.put("event_id", id);
    event.put("timestamp", report.at().toString());
    event.put("platform", report.source().platform());
    event.put("level", "error");
    event.put("environment", settings.environment());
    event.put("release", settings.commit());
    // Sentry would otherwise note the address that a report came from.
    event.put(
        "sdk",
        Map.of(
            "name", "polluxkart.api", "version", "1.0.0", "settings", Map.of("infer_ip", "never")));
    var tags = new LinkedHashMap<String, String>();
    tags.put("source", report.source().name().toLowerCase(Locale.ROOT));
    report.facts().forEach((fact, value) -> tags.put(fact.name().toLowerCase(Locale.ROOT), value));
    event.put("tags", tags);
    if (report.failures().isEmpty()) {
      String title =
          report.facts().getOrDefault(Fact.EVENT, report.facts().getOrDefault(Fact.LOGGER, "error"));
      event.put("message", Map.of("formatted", title));
      event.put("fingerprint", List.of(report.failure()));
    } else {
      event.put(
          "exception",
          Map.of(
              "values",
              // The first cause first, as Sentry orders them.
              report.failures().reversed().stream()
                  .map(failure -> exception(report.source(), failure))
                  .toList()));
    }
    return event;
  }

  private Map<String, Object> exception(Source source, Failure failure) {
    var exception = new LinkedHashMap<String, Object>();
    exception.put("type", failure.type());
    if (!failure.frames().isEmpty()) {
      exception.put(
          "stacktrace",
          Map.of(
              "frames",
              // The nearest call last, as Sentry orders them.
              failure.frames().reversed().stream().map(frame -> line(source, frame)).toList()));
    }
    return exception;
  }

  private Map<String, Object> line(Source source, Frame frame) {
    var line = new LinkedHashMap<String, Object>();
    putIfKnown(line, "module", frame.module());
    line.put("function", frame.function());
    putIfKnown(line, "filename", frame.file());
    if (source == Source.BROWSER) {
      putIfKnown(line, "abs_path", frame.file() == null ? null : site + frame.file());
    }
    putIfKnown(line, "lineno", frame.line());
    putIfKnown(line, "colno", frame.column());
    line.put("in_app", frame.isOurs());
    return line;
  }

  private static void putIfKnown(Map<String, Object> line, String name, @Nullable Object value) {
    if (value != null) {
      line.put(name, value);
    }
  }
}
