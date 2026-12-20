package com.polluxkart.identity.internal;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Counts the slow work on passwords. Where it is left out, the quick answer tells a stranger something, and
 * a test that measures the time would fail now and then for no reason.
 */
@TestConfiguration(proxyBeanMethods = false)
class CountedPasswords {

  static final AtomicInteger SLOW_WORK = new AtomicInteger();

  @Bean
  @Primary
  Passwords realPasswordsThatCount() {
    return new Passwords(
        new PasswordEncoder() {
          @Override
          public String encode(CharSequence password) {
            SLOW_WORK.incrementAndGet();
            return Passwords.ARGON2ID.encode(password);
          }

          @Override
          public boolean matches(CharSequence password, String hash) {
            SLOW_WORK.incrementAndGet();
            return Passwords.ARGON2ID.matches(password, hash);
          }
        });
  }
}
