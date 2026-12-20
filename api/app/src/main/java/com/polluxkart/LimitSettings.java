package com.polluxkart;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param requestsPerMinute what one internet connection may send. Many people can share one, in an office
 *     or on a mobile network.
 */
@Validated
@ConfigurationProperties("polluxkart.limits")
record LimitSettings(@Min(1) int requestsPerMinute) {}
