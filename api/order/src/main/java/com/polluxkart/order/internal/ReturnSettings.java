package com.polluxkart.order.internal;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How long a shopper may ask to return a delivered order (#151).
 *
 * @param days the days of India after the day of delivery: 7, the owner's answer on #169, which the returns policy
 *     promises. It is a setting rather than an admin's page, because it changes together with that text
 */
@Validated
@ConfigurationProperties("polluxkart.returns")
public record ReturnSettings(@Min(1) @Max(30) int days) {

  /** The return window of an order delivered on this day of India. */
  public ReturnWindow windowOf(LocalDate deliveredOn) {
    return ReturnWindow.of(deliveredOn, days);
  }
}
