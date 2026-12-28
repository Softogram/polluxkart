package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * U5 of docs/design/test/issue-151-returns.md: the shop's setting of the days in which a return may be asked for is
 * from 1 to 30 (#151). The shop does not start with another number ({@code SettingsTest}).
 */
class ReturnSettingsTest {

  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void close() {
    FACTORY.close();
  }

  @Test
  void theDaysAreFromOneToThirty() {
    for (int days : new int[] {1, 7, 30}) {
      assertThat(VALIDATOR.validate(new ReturnSettings(days))).as("%d days", days).isEmpty();
    }
    for (int days : new int[] {-1, 0, 31}) {
      assertThat(VALIDATOR.validate(new ReturnSettings(days))).as("%d days", days).hasSize(1);
    }
  }
}
