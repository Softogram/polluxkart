package com.polluxkart;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Starts every service together as one program. It wires them and holds no business rules. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PolluxKartApplication {

  public static void main(String[] args) {
    // Set here and not in a start script, so no way of starting the program can forget it.
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    SpringApplication.run(PolluxKartApplication.class, args);
  }
}
