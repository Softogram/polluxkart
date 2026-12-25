package com.polluxkart;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DatabaseSettings.class)
class DatabaseConfiguration {

  @Bean
  DataSource dataSource(DatabaseSettings settings) {
    var connections =
        DataSourceBuilder.create()
            .type(HikariDataSource.class)
            .url(settings.url())
            .username("pk_app")
            .password(settings.appPassword().reveal())
            .build();
    // A shopper waits this long, in milliseconds, for a free connection and is then told to try again.
    connections.setConnectionTimeout(3_000);
    connections.setValidationTimeout(1_000);
    // Otherwise an error repeats the row's values, such as an email that is already registered.
    connections.addDataSourceProperty("logServerErrorDetail", "false");
    return connections;
  }

  /**
   * Only a real transaction keeps a connection. Otherwise Spring also keeps one for the whole run of a listener with
   * {@code NOT_SUPPORTED}, and ten that wait for Amazon or Razorpay would stop the shop (#156).
   */
  @Bean
  TransactionManagerCustomizer<AbstractPlatformTransactionManager> connectionsOnlyForTransactions() {
    return transactions ->
        transactions.setTransactionSynchronization(
            AbstractPlatformTransactionManager.SYNCHRONIZATION_ON_ACTUAL_TRANSACTION);
  }
}
