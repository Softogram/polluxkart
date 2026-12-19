/**
 * The append-only record of who did what. It is called by other services and never calls them.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared"})
package com.polluxkart.audit;

import org.springframework.modulith.ApplicationModule;
