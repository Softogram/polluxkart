package com.polluxkart;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** One run of a job as the schedule makes it, writing job_succeeded or job_failed, for tests in other packages. */
public final class JobRuns {

  private JobRuns() {}

  public static void runAsScheduled(Job job, JdbcTemplate database) {
    new JobRunner(List.of(), database, Clock.systemUTC()).run(job);
  }
}
