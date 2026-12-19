package com.polluxkart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Starts every service together as one program. It wires them and holds no business rules. */
@SpringBootApplication
public class PolluxKartApplication {

  public static void main(String[] args) {
    SpringApplication.run(PolluxKartApplication.class, args);
  }
}
