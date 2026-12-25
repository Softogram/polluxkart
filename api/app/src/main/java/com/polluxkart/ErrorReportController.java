package com.polluxkart;

import com.polluxkart.ErrorReport.Fact;
import com.polluxkart.ErrorReport.Failure;
import com.polluxkart.ErrorReport.Frame;
import com.polluxkart.ErrorReport.Source;
import com.polluxkart.WebsiteError.Where;
import com.polluxkart.identity.api.BrowserName;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Takes the errors of the website, from its server and from the browsers of its visitors, and reports them like our own
 * (#178). A browser never talks to Sentry, which so never learns a shopper's internet address.
 *
 * <p>Anybody can call this and make something up. So a line about it is a warning, which wakes nobody, and one internet
 * connection has a limit.
 */
@RestController
class ErrorReportController {

  private static final Logger LOG = LoggerFactory.getLogger(ErrorReportController.class);
  private static final Limit PER_CONNECTION = new Limit("website_errors_per_connection", 10, Duration.ofMinutes(10));

  private final ErrorReports reports;
  private final RateLimiter limits;
  private final Clock clock;

  ErrorReportController(ErrorReports reports, RateLimiter limits, Clock clock) {
    this.reports = reports;
    this.limits = limits;
    this.clock = clock;
  }

  /** Answers the same whether it is sent on or not. */
  @PostMapping("/api/v1/error-reports")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void reportWebsiteError(@Valid @RequestBody WebsiteError error, HttpServletRequest request) {
    limits.countConnection(PER_CONNECTION);
    BrowserName known =
        error.where() == Where.BROWSER ? BrowserName.in(request.getHeader(HttpHeaders.USER_AGENT)) : null;
    String browser = known == null ? null : known.value();
    LOG.atWarn()
        .addKeyValue("event", "website_error")
        .addKeyValue("where", error.where())
        .addKeyValue("name", error.name())
        .addKeyValue("code", error.code())
        .addKeyValue("page", error.page())
        .addKeyValue("reference", error.reference())
        .addKeyValue("browser", browser)
        .addKeyValue("at", callsOf(error))
        .log("error on the website");

    var facts = new EnumMap<Fact, String>(Fact.class);
    facts.put(Fact.CODE, error.code());
    facts.put(Fact.PAGE, error.page());
    facts.put(Fact.REFERENCE, error.reference());
    facts.put(Fact.BROWSER, browser);
    facts.put(Fact.REQUEST_ID, MDC.get(RequestIdFilter.REQUEST_ID));
    var failure = new Failure(error.name(), error.frames().stream().map(ErrorReportController::frameOf).toList());
    reports.send(
        new ErrorReport(
            clock.instant(),
            error.where() == Where.BROWSER ? Source.BROWSER : Source.WEBSITE,
            List.of(failure),
            facts));
  }

  private static String callsOf(WebsiteError error) {
    return error.frames().stream()
        .map(call -> call.function() + " " + call.file() + ":" + call.line() + ":" + call.column())
        .collect(Collectors.joining("\n"));
  }

  private static Frame frameOf(WebsiteError.Frame call) {
    return new Frame(
        null, call.function(), call.file(), call.line(), call.column(), !call.file().contains("node_modules"));
  }
}
