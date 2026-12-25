package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;

import com.polluxkart.SentryStandIn.Mood;
import com.polluxkart.SentryStandIn.Received;
import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.ServiceException;
import io.sentry.JsonSerializer;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * What leaves the shop when something breaks (#178). The whole program runs, and a stand-in for Sentry writes down
 * every byte that it gets.
 */
@ExtendWith(OutputCaptureExtension.class)
class ErrorReportsTest {

  /** All that Asha says about herself in one request that breaks. */
  private static final String EMAIL = "asha.verma@example.com";

  private static final String[] PERSONAL = {
    EMAIL, "Asha", "Verma", "MG Road", "560001", "9876543210", "session-of-asha", "token-of-asha", "42.106.7.9"
  };

  private static final String REPORTS = "/api/v1/error-reports";

  private static final MovableClock CLOCK = new MovableClock();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  private static SentryStandIn sentry;
  private static ConfigurableApplicationContext shop;

  @BeforeAll
  static void openTheShop() {
    sentry = new SentryStandIn();
    shop = open("--polluxkart.sentry.send=true", "--polluxkart.sentry.address=" + sentry.address());
  }

  private static ConfigurableApplicationContext open(String... settings) {
    var all = new ArrayList<>(List.of(settings));
    all.add("--server.port=0");
    all.add("--polluxkart.database.url=" + TestDatabase.shared());
    all.add("--polluxkart.razorpay.address=http://127.0.0.1:1");
    all.add("--polluxkart.sentry.environment=local");
    all.add("--polluxkart.sentry.commit=" + SentryStandIn.COMMIT);
    return new SpringApplicationBuilder(PolluxKartApplication.class, Counter.class)
        .initializers(
            (GenericApplicationContext context) ->
                context.registerBean("testClock", Clock.class, () -> CLOCK, bean -> bean.setPrimary(true)))
        .run(all.toArray(String[]::new));
  }

  @AfterAll
  static void closeTheShop() {
    shop.close();
    sentry.close();
  }

  /** After two days every limit is new, and Sentry takes reports again. */
  @BeforeEach
  void aNewDay() {
    CLOCK.advance(Duration.ofDays(2));
    // Every other shop that a test opens and closes makes Spring Boot set up the log anew, without our part.
    listen(false);
    listen(true);
    sentry.be(Mood.TAKES_IT);
    sentry.waiting();
  }

  private static void listen(boolean isOn) {
    var lines = shop.getBean(ReportedLines.class);
    if (isOn) {
      lines.afterPropertiesSet();
    } else {
      lines.destroy();
    }
  }

  @Test
  void anUnexpectedErrorIsOneReportWithNothingAboutTheShopper(CapturedOutput output) throws Exception {
    String requestId = UUID.randomUUID().toString();

    assertThat(ashaPays(requestId).statusCode()).isEqualTo(500);

    Received received = sentry.next();
    Logs.assertNeverMention(received.raw(), PERSONAL);
    assertThat(received.address()).isEqualTo("POST /api/42/envelope/");
    JsonNode report = received.report();
    assertThat(report.path("environment").asString()).isEqualTo("local");
    assertThat(report.path("release").asString()).isEqualTo(SentryStandIn.COMMIT);
    assertThat(report.path("platform").asString()).isEqualTo("java");
    assertThat(received.tag("route").asString()).isEqualTo("/api/v1/test/reports/pay/{email}");
    assertThat(received.tag("method").asString()).isEqualTo("POST");
    assertThat(received.tag("code").asString()).isEqualTo("internal_error");
    assertThat(received.tag("source").asString()).isEqualTo("api");

    JsonNode failures = report.path("exception").path("values");
    assertThat(failures.valueStream().map(failure -> failure.path("type").asString()))
        .as("the first cause first, as Sentry has it")
        .containsExactly("java.lang.IllegalArgumentException", "java.lang.IllegalStateException");
    JsonNode nearest = failures.get(1).path("stacktrace").path("frames").valueStream().toList().getLast();
    assertThat(nearest.path("module").asString()).isEqualTo(Counter.class.getName());
    assertThat(nearest.path("function").asString()).isEqualTo("pay");
    assertThat(nearest.path("filename").asString()).isEqualTo("ErrorReportsTest.java");
    assertThat(nearest.path("lineno").asInt()).isPositive();
    assertThat(nearest.path("in_app").asBoolean()).isTrue();

    // The report leaves out what the exception says, and has the way to it.
    assertThat(received.tag("request_id").asString()).isEqualTo(requestId);
    assertThat(Logs.ofRequest(output, requestId))
        .anySatisfy(line -> assertThat(line.path("stack_trace").asString()).contains("the card of " + EMAIL));

    askFor("/api/v1/test/reports/other");
    assertThat(sentry.next().report().path("exception").toString()).contains("UnsupportedOperationException");
    assertThat(sentry.waiting()).as("one failure, one report").isEmpty();
  }

  /** The whole list of what is sent. A new field here is a new thing that leaves the shop, and needs a reason. */
  @Test
  void nothingElseIsInAReport() throws Exception {
    ashaPays(UUID.randomUUID().toString());

    Received received = sentry.next();
    assertThat(received.headers().keySet())
        .containsExactlyInAnyOrder(
            "Host", "User-agent", "Content-type", "Content-length", "X-sentry-auth");
    assertThat(received.headers().get("X-sentry-auth"))
        .containsExactly(
            "Sentry sentry_version=7, sentry_client=polluxkart-api/1.0.0, sentry_key=" + SentryStandIn.KEY);
    assertThat(received.body().lines().limit(2).toList().toString())
        .matches("\\[\\{\"event_id\":\"[0-9a-f]{32}\"}, \\{(\"type\":\"event\"|\"length\":\\d+|,)+}]");
    assertThat(fieldsIn("", received.report(), new TreeSet<>()))
        .containsExactly(
            "environment",
            "event_id",
            "exception.values[].stacktrace.frames[].filename",
            "exception.values[].stacktrace.frames[].function",
            "exception.values[].stacktrace.frames[].in_app",
            "exception.values[].stacktrace.frames[].lineno",
            "exception.values[].stacktrace.frames[].module",
            "exception.values[].type",
            "level",
            "platform",
            "release",
            "sdk.name",
            "sdk.settings.infer_ip",
            "sdk.version",
            "tags.code",
            "tags.event",
            "tags.logger",
            "tags.method",
            "tags.request_id",
            "tags.route",
            "tags.source",
            "timestamp");
    assertThat(received.report().path("sdk").path("settings").path("infer_ip").asString())
        .as("Sentry must not note where a report came from")
        .isEqualTo("never");
  }

  /** Read by Sentry's own library, which only the tests have. So the words are Sentry's, and not our idea of them. */
  @Test
  void sentryUnderstandsEveryFieldOfIt() throws Exception {
    ashaPays(UUID.randomUUID().toString());
    askFor("/api/v1/test/reports/without-exception");
    call("POST", REPORTS, WEBSITE_ERROR);

    for (Received received : List.of(sentry.next(), sentry.next(), sentry.next())) {
      var options = new SentryOptions();
      var envelope =
          options
              .getEnvelopeReader()
              .read(new ByteArrayInputStream(received.body().getBytes(StandardCharsets.UTF_8)));
      assertThat(envelope.getItems()).hasSize(1);
      SentryEvent event = envelope.getItems().iterator().next().getEvent(new JsonSerializer(options));

      assertThat(event.getEventId()).isEqualTo(envelope.getHeader().getEventId());
      assertThat(event.getUnknown()).as("fields that Sentry does not know").isNull();
      // A line of the log has the time of the computer, and the website's error the time of our clock.
      assertThat(event.getTimestamp())
          .isCloseTo(event.getPlatform().equals("java") ? new Date() : Date.from(CLOCK.instant()), 60_000);
      assertThat(event.getRelease()).isEqualTo(SentryStandIn.COMMIT);
      if (event.getExceptions() == null) {
        assertThat(event.getMessage().getFormatted()).isEqualTo("event_given_up");
        assertThat(event.getMessage().getUnknown()).isNull();
      } else {
        assertThat(event.getExceptions())
            .isNotEmpty()
            .allSatisfy(
                failure -> {
                  assertThat(failure.getUnknown()).isNull();
                  assertThat(failure.getStacktrace().getFrames())
                      .isNotEmpty()
                      .allSatisfy(frame -> assertThat(frame.getUnknown()).isNull());
                });
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
    "GET,  /api/v1/test/reports/missing,   404",
    "GET,  /api/v1/test/reports/sold-out,  409",
    "GET,  /api/v1/test/reports/twice,     409",
    "GET,  /api/v1/products/none,  404",
    "GET,  /api/v1/orders,         401",
    "GET,  /api/v1/error-reports,  401",
    "POST, /api/v1/orders,         403",
    "PUT,  /api/v1/test/reports/missing,   405"
  })
  void anExpectedRefusalIsNoReport(String method, String path, int status) throws Exception {
    assertThat(call(method, path, "{}").statusCode()).isEqualTo(status);

    // Reports go one after another, so an earlier one would have come before this one.
    askFor("/api/v1/test/reports/other");
    assertThat(sentry.next().report().path("exception").toString()).contains("UnsupportedOperationException");
    assertThat(sentry.waiting()).isEmpty();
  }

  @Test
  void theSameFailureIsReportedOnceAnHour() throws Exception {
    for (int i = 0; i < 5; i++) {
      askFor("/api/v1/test/reports/other");
    }
    CLOCK.advance(Duration.ofMinutes(61));
    askFor("/api/v1/test/reports/other");
    ashaPays("a-name-of-the-caller");

    assertThat(sentry.next().tag("route").asString()).isEqualTo("/api/v1/test/reports/other");
    assertThat(sentry.next().tag("route").asString()).isEqualTo("/api/v1/test/reports/other");
    Received last = sentry.next();
    assertThat(last.tag("route").asString()).isEqualTo("/api/v1/test/reports/pay/{email}");
    assertThat(last.tag("request_id").isMissingNode()).as("a name that the caller chose").isTrue();
  }

  @Test
  void aJobThatFailsIsReportedWithItsName() {
    shop.getBean(JobRunner.class)
        .run(
            new TestJob(
                "made_up_expiry",
                () -> {
                  throw new IllegalStateException("the order of " + EMAIL);
                }));

    Received received = sentry.next();
    assertThat(received.tag("job").asString()).isEqualTo("made_up_expiry");
    assertThat(received.tag("event").asString()).isEqualTo("job_failed");
    Logs.assertNeverMention(received.raw(), PERSONAL);
  }

  /** Such as an event whose listener failed eight times. Nobody has the exception any more. */
  @Test
  void anErrorWithoutAnExceptionIsReportedByItsName() throws Exception {
    askFor("/api/v1/test/reports/without-exception");

    Received received = sentry.next();
    assertThat(received.report().path("message").path("formatted").asString()).isEqualTo("event_given_up");
    assertThat(received.tag("listener").asString()).isEqualTo("order.confirmation_email");
    assertThat(received.report().has("exception")).isFalse();
    Logs.assertNeverMention(received.raw(), PERSONAL);
  }

  /** A library writes what it likes. Its text stays in our log, and the report has the name of who wrote it. */
  @Test
  void theTextOfALineStaysHere() throws Exception {
    askFor("/api/v1/test/reports/without-event");

    Received received = sentry.next();
    assertThat(received.report().path("message").path("formatted").asString()).isEqualTo(Counter.class.getName());
    assertThat(received.tag("event").isMissingNode()).isTrue();
    Logs.assertNeverMention(received.raw(), "asha", "owes");
  }

  // Sentry fails

  @ParameterizedTest
  @EnumSource(names = {"SAYS_NOTHING", "STOPS_HALFWAY", "BREAKS"})
  void aRequestNeverWaitsForSentry(Mood mood, CapturedOutput output) throws Exception {
    sentry.be(mood);

    long start = System.nanoTime();
    assertThat(askFor("/api/v1/test/reports/other").statusCode()).isEqualTo(500);
    assertThat(ashaPays("a-name-of-the-caller").statusCode()).isEqualTo(500);
    for (int i = 0; i < 20; i++) {
      assertThat(askFor("/api/v1/health").statusCode()).isEqualTo(200);
    }
    assertThat(Duration.ofNanos(System.nanoTime() - start))
        .as("less than one wait for Sentry")
        .isLessThan(SentryGateway.ANSWER_WITHIN.minusSeconds(1));

    await()
        .atMost(Duration.ofSeconds(15))
        .untilAsserted(() -> assertThat(Logs.withEvent(output, "error_report_not_sent")).hasSize(2));
    assertThat(Logs.withEvent(output, "error_report_not_sent"))
        .allSatisfy(line -> assertThat(line.path("level").asString()).isEqualTo("WARN"));

    // The next one arrives, so the thread that sends has not been lost.
    sentry.waiting();
    sentry.be(Mood.TAKES_IT);
    CLOCK.advance(Duration.ofHours(2));
    askFor("/api/v1/test/reports/other");
    assertThat(sentry.next().tag("route").asString()).isEqualTo("/api/v1/test/reports/other");
  }

  @Test
  void aSentryThatIsGoneChangesNothing(CapturedOutput output) throws Exception {
    var gone = new SentryStandIn();
    String address = gone.address();
    gone.close();
    try (var other = open("--polluxkart.sentry.send=true", "--polluxkart.sentry.address=" + address)) {
      assertThat(call(other, "GET", "/api/v1/test/reports/other", null).statusCode()).isEqualTo(500);
      assertThat(call(other, "GET", "/api/v1/health", null).statusCode()).isEqualTo(200);
      await()
          .atMost(Duration.ofSeconds(15))
          .untilAsserted(
              () ->
                  assertThat(Logs.withEvent(output, "error_report_not_sent"))
                      .extracting(line -> line.path("reason").asString())
                      .contains("ConnectException"));
    }
  }

  /**
   * The free plan is used up, or something breaks everywhere at once. Asked without the thread that sends, or the clock
   * could move on while a report waits for it.
   */
  @ParameterizedTest
  @CsvSource({"120, 119", ", 59", "soon, 59"})
  void isQuietForAsLongAsSentryWants(String retryAfter, int seconds, CapturedOutput output) {
    var gateway = new SentryGateway(settings(), "https://shop.test", CLOCK);
    try {
      sentry.wantNoMoreFor(retryAfter);
      gateway.send(madeUp(ErrorReport.Source.API, 1));
      assertThat(sentry.waiting()).hasSize(1);
      assertThat(Logs.withEvent(output, "error_report_not_sent")).hasSize(1);
      sentry.be(Mood.TAKES_IT);

      CLOCK.advance(Duration.ofSeconds(seconds));
      gateway.send(madeUp(ErrorReport.Source.API, 2));
      assertThat(sentry.waiting()).as("in the pause").isEmpty();
      CLOCK.advance(Duration.ofSeconds(2));
      gateway.send(madeUp(ErrorReport.Source.API, 3));
      assertThat(sentry.waiting()).as("after the pause").hasSize(1);
    } finally {
      gateway.close();
    }
  }

  /** The address in the settings is in the EU, and the one that an answer names may be anywhere. */
  @Test
  void aReportIsNotSentOnToAnotherAddress(CapturedOutput output) throws Exception {
    sentry.be(Mood.SENDS_ELSEWHERE);
    askFor("/api/v1/test/reports/other");
    await().untilAsserted(() -> assertThat(Logs.withEvent(output, "error_report_not_sent")).hasSize(1));

    assertThat(sentry.waiting()).extracting(Received::address).containsExactly("POST /api/42/envelope/");
  }

  /** Everything breaks at once while Sentry says nothing. 150 reports are allowed, and 101 have a place. */
  @Test
  void aReportWithoutAPlaceIsDroppedAndNobodyNotices() throws Exception {
    sentry.be(Mood.SAYS_NOTHING);
    var reports = new ErrorReports(settings(), new InMemoryRateLimiter(CLOCK), CLOCK, "https://shop.test");
    try {
      assertThatCode(
              () -> {
                for (int i = 0; i < 100; i++) {
                  reports.send(madeUp(ErrorReport.Source.API, i));
                  reports.send(madeUp(ErrorReport.Source.WEBSITE, i));
                }
              })
          .doesNotThrowAnyException();
    } finally {
      long start = System.nanoTime();
      reports.destroy();
      assertThat(Duration.ofNanos(System.nanoTime() - start))
          .as("a stop does not wait for all of them")
          .isLessThan(Duration.ofSeconds(10));
    }
  }

  // The website

  private static final String WEBSITE_ERROR =
      """
      {"where":"BROWSER","name":"TypeError","code":"react-418","page":"/orders","reference":null,
       "frames":[{"function":"r","file":"/_next/static/chunks/0-pc448.js","line":1,"column":3482},
                 {"function":"<anonymous>","file":"/_next/static/chunks/main.js","line":2,"column":7}]}""";

  @Test
  void anErrorInABrowserIsReportedWithNothingAboutTheShopper(CapturedOutput output) throws Exception {
    assertThat(call("POST", REPORTS, WEBSITE_ERROR).statusCode()).isEqualTo(204);

    Received received = sentry.next();
    Logs.assertNeverMention(received.raw(), PERSONAL);
    assertThat(received.report().path("platform").asString()).isEqualTo("javascript");
    assertThat(received.tag("source").asString()).isEqualTo("browser");
    assertThat(received.tag("page").asString()).isEqualTo("/orders");
    assertThat(received.tag("code").asString()).isEqualTo("react-418");
    assertThat(received.tag("browser").asString()).isEqualTo("Chrome on Android");
    JsonNode failure = received.report().path("exception").path("values").get(0);
    assertThat(failure.path("type").asString()).isEqualTo("TypeError");
    assertThat(failure.path("stacktrace").path("frames").get(1).toString())
        .as("the nearest call last, with the address where Sentry finds the source")
        .isEqualTo(
            """
            {"function":"r","filename":"/_next/static/chunks/0-pc448.js",\
            "abs_path":"https://shop.test/_next/static/chunks/0-pc448.js",\
            "lineno":1,"colno":3482,"in_app":true}""");

    assertThat(Logs.withEvent(output, "website_error"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).as("a stranger can write this line").isEqualTo("WARN");
              assertThat(line.path("at").asString()).startsWith("r /_next/static/chunks/0-pc448.js:1:3482\n");
              assertThat(line.path("requestId").asString()).isEqualTo(received.tag("request_id").asString());
            });
  }

  @Test
  void anErrorOnTheServerOfTheWebsiteIsReportedToo() throws Exception {
    String error =
        """
        {"where":"SERVER","name":"Error","code":"unreachable","page":"/p/[slug]",
         "reference":"1234567890","frames":[
           {"function":"render","file":"node_modules/react/index.js","line":5,"column":9},
           {"function":"q","file":"server/chunks/ssr/[root].js","line":1,"column":2}]}""";
    assertThat(call("POST", REPORTS, error).statusCode()).isEqualTo(204);

    Received received = sentry.next();
    assertThat(received.report().path("platform").asString()).isEqualTo("node");
    assertThat(received.tag("source").asString()).isEqualTo("website");
    assertThat(received.tag("reference").asString()).isEqualTo("1234567890");
    assertThat(received.tag("browser").isMissingNode()).as("a server has none").isTrue();
    JsonNode frames = received.report().path("exception").path("values").get(0).path("stacktrace").path("frames");
    assertThat(frames.get(0).path("in_app").asBoolean()).isTrue();
    assertThat(frames.get(0).has("abs_path")).isFalse();
    assertThat(frames.get(1).path("in_app").asBoolean()).as("a library").isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"name\":\"TypeError\" -> \"name\":\"asha.verma@example.com\"",
        "\"name\":\"TypeError\" -> \"name\":\"no price for Asha\"",
        "\"page\":\"/orders\" -> \"page\":\"/orders?email=asha.verma@example.com\"",
        "\"page\":\"/orders\" -> \"page\":\"/orders/9876543210\"",
        "\"page\":\"/orders\" -> \"page\":\"https://shop.test/orders\"",
        "\"code\":\"react-418\" -> \"code\":\"9876543210\"",
        "\"reference\":null -> \"reference\":\"asha.verma@example.com\"",
        "\"function\":\"r\" -> \"function\":\"Asha Verma\"",
        "\"file\":\"/_next/static/chunks/main.js\" -> \"file\":\"/orders?email=asha.verma@example.com\"",
        "\"line\":1 -> \"line\":0",
        "\"where\":\"BROWSER\" -> \"where\":\"API\""
      })
  void aReportThatHoldsMoreIsRefused(String change) throws Exception {
    String[] fromTo = change.split(" -> ");
    assertThat(WEBSITE_ERROR).contains(fromTo[0]);

    assertThat(call("POST", REPORTS, WEBSITE_ERROR.replace(fromTo[0], fromTo[1])).statusCode()).isEqualTo(400);

    call("POST", REPORTS, WEBSITE_ERROR);
    assertThat(sentry.next().tag("page").asString()).isEqualTo("/orders");
    assertThat(sentry.waiting()).isEmpty();
  }

  /** Whoever makes up reports soon meets a limit, and cannot use up what is left for the API. */
  @Test
  void madeUpReportsHaveALimitAndNeverSilenceTheApi() throws Exception {
    var statuses = new ArrayList<Integer>();
    for (int i = 0; i < 11; i++) {
      statuses.add(call("POST", REPORTS, WEBSITE_ERROR.replace("\"line\":1", "\"line\":10" + i)).statusCode());
    }
    assertThat(statuses).startsWith(204).endsWith(429).filteredOn(status -> status == 204).hasSize(10);

    var reports = shop.getBean(ErrorReports.class);
    for (int i = 0; i < 100; i++) {
      reports.send(madeUp(ErrorReport.Source.WEBSITE, i));
    }
    askFor("/api/v1/test/reports/other");
    for (int i = 0; i < ErrorReports.OF_THE_WEBSITE.times(); i++) {
      assertThat(sentry.next().tag("source").asString()).as("report " + i).isNotEqualTo("api");
    }
    assertThat(sentry.next().tag("source").asString()).as("after the last one of the website").isEqualTo("api");
  }

  /** 5,000 a month are free, and a month has at most 31 days. On the first day, a budget can be used twice. */
  @Test
  void theBudgetsOfAMonthStayBelowWhatIsFree() {
    int aDay = ErrorReports.OF_THE_API.times() + ErrorReports.OF_THE_WEBSITE.times();
    assertThat(aDay * 32).isLessThan(5000);
    assertThat(ErrorReports.OF_THE_API.per()).isEqualTo(Duration.ofDays(1));
    assertThat(ErrorReports.OF_THE_WEBSITE.per()).isEqualTo(Duration.ofDays(1));
  }

  private static SentrySettings settings() {
    return new SentrySettings(true, sentry.address(), "local", SentryStandIn.COMMIT);
  }

  private static ErrorReport madeUp(ErrorReport.Source source, int line) {
    var frame = new ErrorReport.Frame(null, "r", "/_next/static/chunks/main.js", line + 1, 1, true);
    return new ErrorReport(
        CLOCK.instant(), source, List.of(new ErrorReport.Failure("Error", List.of(frame))), Map.of());
  }

  // Switched off

  /** As on a developer's machine and in the checks, and until the owner has an account at Sentry. */
  @Test
  void nothingIsSentWhenReportsAreOff(CapturedOutput output) throws Exception {
    // The other shop of this test would report what this one logs.
    listen(false);
    try (var quiet = open("--polluxkart.sentry.send=false", "--polluxkart.sentry.address=" + sentry.address())) {
      assertThat(call(quiet, "GET", "/api/v1/test/reports/other", null).statusCode()).isEqualTo(500);
      assertThat(call(quiet, "POST", REPORTS, WEBSITE_ERROR).statusCode()).isEqualTo(204);
    }
    // A program that stops sends what still waits, so whatever it wanted to send would be here.
    assertThat(sentry.waiting()).isEmpty();
    assertThat(Logs.withEvent(output, "request_failed")).hasSize(1);
    assertThat(Logs.withEvent(output, "website_error")).hasSize(1);
  }

  /** An error in the last second of a release is one that matters. */
  @Test
  void aStopSendsWhatStillWaits() throws Exception {
    sentry.be(Mood.TAKES_ITS_TIME);
    try (var other = open("--polluxkart.sentry.send=true", "--polluxkart.sentry.address=" + sentry.address())) {
      for (int i = 0; i < 20; i++) {
        other.getBean(ErrorReports.class).send(madeUp(ErrorReport.Source.API, i));
      }
    }
    assertThat(sentry.waiting()).hasSize(20);
  }

  // Asking the shop

  /** A request with everything personal in it, in every place that a request has. */
  private static HttpResponse<String> ashaPays(String requestId) throws Exception {
    return CLIENT.send(
        HttpRequest.newBuilder(address(shop, "/api/v1/test/reports/pay/" + EMAIL + "?name=Asha&phone=9876543210"))
            .header("X-Request-Id", requestId)
            .header("X-Forwarded-For", "42.106.7.9")
            .header("Cookie", "__Host-pk_session=session-of-asha")
            .header("Authorization", "Bearer token-of-asha")
            .header("Referer", "https://shop.test/account?email=" + EMAIL)
            .header("Content-Type", "application/json")
            .POST(
                BodyPublishers.ofString(
                    "{\"name\":\"Asha Verma\",\"address\":\"12 MG Road\",\"pincode\":\"560001\"}"))
            .build(),
        BodyHandlers.ofString());
  }

  private static HttpResponse<String> askFor(String path) throws Exception {
    return call("GET", path, null);
  }

  private static HttpResponse<String> call(String method, String path, String json) throws Exception {
    return call(shop, method, path, json);
  }

  private static HttpResponse<String> call(
      ConfigurableApplicationContext shop, String method, String path, String json) throws Exception {
    return CLIENT.send(
        HttpRequest.newBuilder(address(shop, path))
            .header("X-Forwarded-For", "42.106.7.9")
            .header("Cookie", "__Host-pk_guest=session-of-asha")
            .header("Content-Type", "application/json")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile")
            .method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json))
            .build(),
        BodyHandlers.ofString());
  }

  private static URI address(ConfigurableApplicationContext shop, String path) {
    return URI.create("http://127.0.0.1:" + shop.getEnvironment().getProperty("local.server.port") + path);
  }

  private static TreeSet<String> fieldsIn(String path, JsonNode node, TreeSet<String> found) {
    if (node.isObject()) {
      node.propertyStream()
          .forEach(
              field -> fieldsIn(path.isEmpty() ? field.getKey() : path + "." + field.getKey(), field.getValue(), found));
    } else if (node.isArray()) {
      node.forEach(element -> fieldsIn(path + "[]", element, found));
    } else {
      found.add(path);
    }
    return found;
  }

  /** A made-up counter of the shop, where everything goes wrong. */
  @RestController
  @Import(TestRoutes.class)
  static class Counter {

    private final EntityManager database;

    Counter(EntityManager database) {
      this.database = database;
    }

    /** What an exception says is written for our logs, and nobody checks it for names. */
    @PostMapping("/api/v1/test/reports/pay/{email}")
    String pay(@PathVariable String email, @RequestBody Map<String, String> body) {
      throw new IllegalStateException(
          "the card of " + email, new IllegalArgumentException("no such card: " + body.get("name")));
    }

    @GetMapping("/api/v1/test/reports/other")
    String other() {
      throw new UnsupportedOperationException();
    }

    @GetMapping("/api/v1/test/reports/missing")
    String missing() {
      throw new ServiceException(CommonErrorCode.NOT_FOUND, "the order of " + EMAIL);
    }

    @GetMapping("/api/v1/test/reports/sold-out")
    String soldOut() {
      throw new ServiceException(Refusal.SOLD_OUT, "the last one went to " + EMAIL);
    }

    /** As every service does with a rule of the database: Hibernate logs the refusal too, and we expected it. */
    @GetMapping("/api/v1/test/reports/twice")
    String twice() {
      try {
        return database.createNativeQuery("SELECT 1 / 0").getSingleResult().toString();
      } catch (PersistenceException e) {
        throw new ServiceException(Refusal.SOLD_OUT, "there already", e);
      }
    }

    @GetMapping("/api/v1/test/reports/without-exception")
    String withoutException() {
      LoggerFactory.getLogger(Counter.class)
          .atError()
          .addKeyValue("event", "event_given_up")
          .addKeyValue("listener", "order.confirmation_email")
          .addKeyValue("orderNumber", "PK-9876543210")
          .log("the email to {} was given up", EMAIL);
      return "";
    }

    @GetMapping("/api/v1/test/reports/without-event")
    String withoutEvent() {
      LoggerFactory.getLogger(Counter.class).error("asha owes us money");
      return "";
    }
  }

  enum Refusal implements ErrorCode {
    SOLD_OUT;

    @Override
    public String code() {
      return "sold_out_in_a_test";
    }

    @Override
    public ErrorCategory category() {
      return ErrorCategory.FAILED_PRECONDITION;
    }

    @Override
    public String title() {
      return "Sold out";
    }
  }
}
