package com.polluxkart;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Everything that a report of an error may tell Sentry, and so everything that may leave the shop (#178). It is a list
 * of what is allowed: whatever has no place here cannot be sent, and whatever has a place must have the form of its
 * place. So there is nothing to remove afterwards, and nothing to forget.
 *
 * <p>The message of an exception has no place. It is written for our logs, and can repeat what a shopper typed. The
 * request id has one, and leads to the line in the logs that has the message.
 *
 * @param failures the exception and then its causes, as Java orders them. None when an error was logged without one
 */
record ErrorReport(Instant at, Source source, List<Failure> failures, Map<Fact, String> facts) {

  /** More causes than these say nothing new. */
  static final int MOST_FAILURES = 5;

  /** The nearest ones. An endless recursion has thousands. */
  static final int MOST_FRAMES = 60;

  ErrorReport {
    failures = failures.stream().limit(MOST_FAILURES).toList();
    var fitting = new EnumMap<Fact, String>(Fact.class);
    facts.forEach(
        (fact, value) -> {
          if (fact.fits(value)) {
            fitting.put(fact, value);
          }
        });
    facts = Map.copyOf(fitting);
  }

  /** Which program broke, in the words that Sentry has for it. */
  enum Source {
    API("java"),
    BROWSER("javascript"),
    WEBSITE("node");

    private final String platform;

    Source(String platform) {
      this.platform = platform;
    }

    String platform() {
      return platform;
    }
  }

  /** What a report may say besides the failure. A value of another form stays here. */
  enum Fact {
    EVENT("[a-z][a-z_]{0,59}"),
    CODE("[a-z][a-z_]{0,59}(-[0-9]{1,4})?"),
    METHOD("GET|HEAD|POST|PUT|PATCH|DELETE|OPTIONS"),
    /** The pattern of an address, such as /api/v1/orders/{number}, and never an address. */
    ROUTE("/[A-Za-z0-9/{}*_-]{0,149}"),
    LISTENER("[a-z]{1,30}\\.[a-z0-9_]{1,60}"),
    JOB("[a-z][a-z0-9_]{0,59}"),
    LOGGER("[A-Za-z][A-Za-z0-9_.$/\\[\\]-]{0,199}"),
    /** Only one that we made ourselves. A caller may name its request, with a phone number too. */
    REQUEST_ID("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"),
    PAGE(WebsiteError.PAGE),
    /** The number that the shopper reads on the page that broke. */
    REFERENCE(WebsiteError.REFERENCE),
    BROWSER("[A-Za-z]{2,20}( [A-Za-z]{2,20}){0,4}");

    private final Pattern form;

    Fact(String form) {
      this.form = Pattern.compile(form);
    }

    boolean fits(@Nullable String value) {
      return value != null && form.matcher(value).matches();
    }
  }

  /**
   * One exception.
   *
   * @param frames where it happened: the nearest call first, as Java orders them
   */
  record Failure(String type, List<Frame> frames) {

    Failure {
      type = codeOnly(type);
      frames = frames.stream().limit(MOST_FRAMES).toList();
    }
  }

  /**
   * One line of a stack trace.
   *
   * @param module the class, which only Java has
   * @param isOurs whether we wrote it, and not a library
   */
  record Frame(
      @Nullable String module,
      String function,
      @Nullable String file,
      @Nullable Integer line,
      @Nullable Integer column,
      boolean isOurs) {

    Frame {
      module = module == null ? null : codeOnly(module);
      function = codeOnly(function);
      file = file == null ? null : codeOnly(file);
      line = line == null || line < 1 ? null : line;
      column = column == null || column < 1 ? null : column;
    }
  }

  /**
   * Two reports with the same text here are the same failure, as somebody who has to repair it would say. The nearest
   * line of our own decides, because that is where one looks.
   */
  String failure() {
    return source
        + " "
        + facts.get(Fact.EVENT)
        + " "
        + facts.get(Fact.CODE)
        + failures.stream()
            .map(failure -> " " + failure.type() + " " + nearest(failure.frames()))
            .collect(Collectors.joining())
        + (failures.isEmpty()
            ? " " + facts.get(Fact.LOGGER) + " " + facts.get(Fact.LISTENER) + " " + facts.get(Fact.JOB)
            : "");
  }

  private static @Nullable Frame nearest(List<Frame> frames) {
    return frames.stream()
        .filter(Frame::isOurs)
        .findFirst()
        .orElseGet(() -> frames.isEmpty() ? null : frames.getFirst());
  }

  private static final Pattern CODE = Pattern.compile("[A-Za-z0-9_.$/<>@+()\\[\\]~-]{1,300}");

  /** Names of classes, methods and files are code, and code has no spaces. A sentence is something else. */
  private static String codeOnly(String name) {
    return CODE.matcher(name).matches() ? name : "?";
  }
}
