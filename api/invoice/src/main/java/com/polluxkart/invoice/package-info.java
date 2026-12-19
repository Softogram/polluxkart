/**
 * GST invoices, credit notes and financial-year numbering.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "notification::api", "audit::api"})
package com.polluxkart.invoice;

import org.springframework.modulith.ApplicationModule;
