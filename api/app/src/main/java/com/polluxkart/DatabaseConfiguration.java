package com.polluxkart;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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
    // Otherwise an error repeats the row's values, such as an email that is already registered.
    connections.addDataSourceProperty("logServerErrorDetail", "false");
    return connections;
  }
}
