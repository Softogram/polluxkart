package com.polluxkart;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.provider.sql.DatabaseProduct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Runs a job on one server at a time, and leaves one log line for each run. */
@Component
class JobRunner {

  /** The name under which every line of a run has the name of its job. */
  static final String JOB = "job";

  private static final Logger LOG = LoggerFactory.getLogger(JobRunner.class);

  private final LockingTaskExecutor lock;
  private final Clock clock;

  JobRunner(List<Job> jobs, JdbcTemplate database, Clock clock) {
    refuseImpossible(jobs);
    this.clock = clock;
    this.lock =
        new DefaultLockingTaskExecutor(
            new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                    .withJdbcTemplate(database)
                    .withTableName("platform.shedlock")
                    // Left out, it asks the database, and one that is down looks like an unknown kind.
                    .withDatabaseProduct(DatabaseProduct.POSTGRES_SQL)
                    // Two servers never agree on the time exactly, and the database has only one.
                    .usingDbTime()
                    .build()));
  }

  /** Never throws, because the next run should happen whatever this one did. */
  void run(Job job) {
    try (var name = MDC.putCloseable(JOB, job.name())) {
      try {
        lock.executeWithLock(
            (Runnable) () -> work(job),
            new LockConfiguration(clock.instant(), job.name(), job.atMost(), Duration.ZERO));
      } catch (Exception e) {
        LOG.atError().setCause(e).addKeyValue("event", "job_failed").log("job failed");
      }
    }
  }

  private static void work(Job job) {
    long start = System.nanoTime();
    int count = job.run();
    LOG.atInfo()
        .addKeyValue("event", "job_succeeded")
        .addKeyValue("count", count)
        .addKeyValue("durationMs", Duration.ofNanos(System.nanoTime() - start).toMillis())
        .log("job succeeded");
  }

  private static void refuseImpossible(List<Job> jobs) {
    var names = new HashSet<String>();
    for (Job job : jobs) {
      if (!job.name().matches("[a-z][a-z0-9]*(_[a-z0-9]+)*")) {
        throw new IllegalStateException(
            "the job " + job.name() + " is not in the form small_letters_with_underscores");
      }
      if (!names.add(job.name())) {
        // They would share one lock, and one of them might never run.
        throw new IllegalStateException("two jobs are called " + job.name());
      }
      if (!job.every().isPositive() || !job.atMost().isPositive()) {
        throw new IllegalStateException(
            "the job " + job.name() + " needs a time for every and for atMost");
      }
    }
  }
}
