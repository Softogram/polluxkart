/**
 * The checkout quote, orders and their states. This service orchestrates the others.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(
    allowedDependencies = {
      "shared",
      "identity::api",
      "catalog::api",
      "inventory::api",
      "cart::api",
      "promotion::api",
      "payment::api",
      "shipping::api",
      "invoice::api",
      "notification::api",
      "audit::api"
    })
package com.polluxkart.order;

import org.springframework.modulith.ApplicationModule;
