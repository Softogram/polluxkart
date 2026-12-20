/**
 * Razorpay payments, webhooks, refunds and reconciliation.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "notification::api", "audit::api"})
package com.polluxkart.payment;

import org.springframework.modulith.ApplicationModule;
