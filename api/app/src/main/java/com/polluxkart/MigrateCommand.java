package com.polluxkart;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * What {@code java -jar app.jar migrate} runs. It is not marked {@code @Configuration} on purpose: the shop
 * would then find it while starting, and run the migrations itself.
 */
@EnableConfigurationProperties(MigratorSettings.class)
class MigrateCommand {

  @Bean
  ApplicationRunner migrate(MigratorSettings settings) {
    return arguments -> new Migrations().run(settings.url(), settings.migratorPassword().reveal());
  }
}
