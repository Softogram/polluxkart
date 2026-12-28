package com.polluxkart.invoice.internal;

import com.polluxkart.shared.Money;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * What the law may change about GSTR-1, the return for which the accountant gets the shop's numbers (#158).
 *
 * @param largeSaleAboveRupees a sale to another state above this, GST included, is listed by itself: ₹1 lakh since
 *     1 August 2024 (rule 59(4) of the CGST Rules, Notification 12/2024-Central Tax), and ₹2.5 lakh before
 */
@Validated
@ConfigurationProperties("polluxkart.gstr1")
public record Gstr1Settings(@Min(1) @Max(10_000_000) int largeSaleAboveRupees) {

  Money largeSaleAbove() {
    return new Money(largeSaleAboveRupees * 100L);
  }
}
