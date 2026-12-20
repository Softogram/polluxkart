package com.polluxkart;

import java.sql.Connection;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class HealthConfiguration {

  /** The public answer is the internal readiness check, so the two can never disagree for long. */
  @Bean
  StoreHealth storeHealth(HealthEndpoint internal, Clock clock) {
    return new StoreHealth(
        () -> Status.UP.equals(internal.healthForPath("readiness").getStatus()), clock);
  }

  /**
   * Takes the place of Spring Boot's own database check, which waits for ever when the database has gone
   * silent. The bean's name is what makes it do so.
   */
  @Bean
  HealthIndicator dbHealthIndicator(DataSource database) {
    return new AbstractHealthIndicator("the database check failed") {
      @Override
      protected void doHealthCheck(Health.Builder health) throws Exception {
        try (Connection connection = database.getConnection()) {
          health.status(connection.isValid(2) ? Status.UP : Status.DOWN);
        }
      }
    };
  }
}
