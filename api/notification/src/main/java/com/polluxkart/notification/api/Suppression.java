package com.polluxkart.notification.api;

import java.time.Instant;

/** An address that gets no email from us, why, and since when. */
public record Suppression(SuppressionReason reason, Instant since) {}
