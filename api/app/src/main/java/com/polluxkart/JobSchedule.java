package com.polluxkart;

import com.polluxkart.shared.Job;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Starts every job again and again, in the shop that is open and not in a command next to it. The setting
 * switches it off in tests only.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnWebApplication
@ConditionalOnBooleanProperty(name = "polluxkart.jobs.scheduled", matchIfMissing = true)
class JobSchedule implements SchedulingConfigurer {

  private final List<Job> jobs;
  private final JobRunner runner;

  JobSchedule(List<Job> jobs, JobRunner runner) {
    this.jobs = jobs;
    this.runner = runner;
  }

  /**
   * At a fixed rate and not with a fixed pause, because all pauses would share one thread, and a slow job
   * would hold up the others. A job slower than its interval does not overtake itself, thanks to its lock.
   */
  @Override
  public void configureTasks(ScheduledTaskRegistrar schedule) {
    for (Job job : jobs) {
      // The first run is at once. A job that runs daily would otherwise never run when we release daily.
      schedule.addFixedRateTask(
          new FixedRateTask(() -> runner.run(job), job.every(), Duration.ZERO));
    }
  }
}
