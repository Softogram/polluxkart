/**
 * Coupons, their limits and their use.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "catalog::api", "audit::api"})
package com.polluxkart.promotion;

import org.springframework.modulith.ApplicationModule;
