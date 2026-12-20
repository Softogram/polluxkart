/**
 * Who a shopper or an admin is: accounts, sign-in, sessions and addresses.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "notification::api", "audit::api"})
package com.polluxkart.identity;

import org.springframework.modulith.ApplicationModule;
