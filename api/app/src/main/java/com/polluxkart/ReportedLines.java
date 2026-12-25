package com.polluxkart;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import com.polluxkart.ErrorReport.Fact;
import com.polluxkart.ErrorReport.Failure;
import com.polluxkart.ErrorReport.Frame;
import com.polluxkart.ErrorReport.Source;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Makes one report of every line of the log at the level {@code ERROR}, which says that a person must look at it
 * (#178). So whoever logs an error has reported it, and nobody has to think of both. An expected refusal, such as a 404,
 * is logged as {@code INFO}, and what is tried again as {@code WARN}, so neither becomes a report.
 */
@Component
class ReportedLines extends UnsynchronizedAppenderBase<ILoggingEvent>
    implements InitializingBean, DisposableBean {

  /**
   * Hibernate writes here whenever the database refuses something, also when our own code expects the refusal and
   * answers it. When it was not expected, the exception arrives in a line of our own.
   */
  static final String EVERY_REFUSAL_OF_THE_DATABASE = "org.hibernate.orm.jdbc.error";

  private static final String OUR_CODE = "com.polluxkart.";

  private final ErrorReports reports;

  ReportedLines(ErrorReports reports) {
    this.reports = reports;
  }

  @Override
  public void afterPropertiesSet() {
    if (reports.isOn()) {
      setName("error-reports");
      setContext(everyLine().getLoggerContext());
      start();
      everyLine().addAppender(this);
    }
  }

  @Override
  public void destroy() {
    everyLine().detachAppender(this);
    stop();
  }

  private static Logger everyLine() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }

  /** Runs on the thread that logs, which belongs to somebody's request. */
  @Override
  protected void append(ILoggingEvent line) {
    if (line.getLevel().isGreaterOrEqual(Level.ERROR)
        && !line.getLoggerName().equals(EVERY_REFUSAL_OF_THE_DATABASE)) {
      reports.send(
          new ErrorReport(line.getInstant(), Source.API, failuresIn(line.getThrowableProxy()), factsIn(line)));
    }
  }

  private static Map<Fact, String> factsIn(ILoggingEvent line) {
    var facts = new EnumMap<Fact, String>(Fact.class);
    facts.put(Fact.LOGGER, line.getLoggerName());
    if (line.getKeyValuePairs() != null) {
      line.getKeyValuePairs()
          .forEach(
              pair -> {
                switch (pair.key) {
                  case "event" -> facts.put(Fact.EVENT, String.valueOf(pair.value));
                  case "code" -> facts.put(Fact.CODE, String.valueOf(pair.value));
                  case "method" -> facts.put(Fact.METHOD, String.valueOf(pair.value));
                  case "route" -> facts.put(Fact.ROUTE, String.valueOf(pair.value));
                  case "listener" -> facts.put(Fact.LISTENER, String.valueOf(pair.value));
                  // Everything else stays in the log, such as the number of an order.
                  default -> {}
                }
              });
    }
    var thread = line.getMDCPropertyMap();
    facts.put(Fact.REQUEST_ID, thread.get(RequestIdFilter.REQUEST_ID));
    facts.put(Fact.JOB, thread.get(JobRunner.JOB));
    return facts;
  }

  private static List<Failure> failuresIn(IThrowableProxy exception) {
    var failures = new ArrayList<Failure>();
    for (var e = exception; e != null && failures.size() < ErrorReport.MOST_FAILURES; e = e.getCause()) {
      failures.add(
          new Failure(
              e.getClassName(),
              Arrays.stream(e.getStackTraceElementProxyArray())
                  .limit(ErrorReport.MOST_FRAMES)
                  .map(frame -> frameOf(frame.getStackTraceElement()))
                  .toList()));
    }
    return failures;
  }

  private static Frame frameOf(StackTraceElement call) {
    return new Frame(
        call.getClassName(),
        call.getMethodName(),
        call.getFileName(),
        call.getLineNumber(),
        null,
        call.getClassName().startsWith(OUR_CODE));
  }
}
