package com.polluxkart.notification.internal;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Says so when emails have waited for too long. An alarm looks for the line that it writes. */
@Component
class EmailBacklog implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(EmailBacklog.class);

  private static final Duration TOO_LONG = Duration.ofMinutes(15);

  private final Outbox outbox;
  private final Clock clock;

  EmailBacklog(Outbox outbox, Clock clock) {
    this.outbox = outbox;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "email_backlog";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(5);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(1);
  }

  @Override
  public int run() {
    var backlog = outbox.waitingLongerThan(TOO_LONG);
    backlog.ifPresent(
        found ->
            LOG.atWarn()
                .addKeyValue("event", "outbox_backlog")
                .addKeyValue("count", found.emails())
                .addKeyValue(
                    "oldestMinutes", Duration.between(found.oldest(), clock.instant()).toMinutes())
                .log("emails are waiting"));
    return backlog.map(Outbox.Backlog::emails).orElse(0);
  }
}
