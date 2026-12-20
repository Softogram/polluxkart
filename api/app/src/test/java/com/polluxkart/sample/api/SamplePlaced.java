package com.polluxkart.sample.api;

import com.polluxkart.shared.Money;
import java.time.Instant;

/** Stands in for a real event, which no service has yet. */
public record SamplePlaced(String id, Money total, Instant at) {}
