/**
 * Reviews from shoppers who bought the product, and their moderation.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(
    allowedDependencies = {
      "shared",
      "order::api",
      "catalog::api",
      "notification::api",
      "audit::api"
    })
package com.polluxkart.review;

import org.springframework.modulith.ApplicationModule;
