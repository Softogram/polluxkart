/**
 * Product pictures: uploads, file checks and image records.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "audit::api"})
package com.polluxkart.media;

import org.springframework.modulith.ApplicationModule;
