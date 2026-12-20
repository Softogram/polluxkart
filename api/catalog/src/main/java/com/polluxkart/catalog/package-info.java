/**
 * What the shop sells: categories, brands, products, SKUs and search.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "media::api", "audit::api"})
package com.polluxkart.catalog;

import org.springframework.modulith.ApplicationModule;
