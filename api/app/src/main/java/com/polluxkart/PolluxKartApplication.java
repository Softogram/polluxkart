package com.polluxkart;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Bean;

/** Starts every service together as one program. It wires them and holds no business rules. */
// Left in, this one invents a user and writes the password into the log.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableConfigurationProperties(LimitSettings.class)
public class PolluxKartApplication {

  /** Code asks this for the time, so that a test can move it. */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  /**
   * With no command it opens the shop. {@code migrate} updates the database and stops. The ones for
   * admins, with an email address, are in {@link AdminCommand}, and {@code import-pincodes} with a file is
   * {@link ImportPincodesCommand}.
   */
  public static void main(String[] args) {
    // Set here and not in a start script, so no way of starting the program can forget it.
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

    List<String> command = Arrays.stream(args).filter(arg -> !arg.startsWith("--")).toList();
    if (command.isEmpty()) {
      SpringApplication.run(PolluxKartApplication.class, args);
    } else if (command.equals(List.of("migrate"))) {
      new SpringApplicationBuilder(MigrateCommand.class)
          .web(WebApplicationType.NONE)
          .run(args)
          .close();
    } else if (command.size() == 2 && AdminCommand.named(command.getFirst()).isPresent()) {
      AdminCommand.named(command.getFirst()).get().run(command.get(1), args);
    } else if (command.size() == 2 && command.getFirst().equals(ImportPincodesCommand.NAME)) {
      ImportPincodesCommand.run(command.get(1), args);
    } else {
      // Not the rest, which may be somebody's address.
      throw new IllegalArgumentException(
          "unknown command "
              + command.getFirst()
              + ". There are migrate, make-admin, remove-admin, forget-authenticator and allow-email"
              + " with one email address, and import-pincodes with one file");
    }
  }
}
