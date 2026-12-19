/**
 * What a shopper intends to buy, and the wishlist.
 *
 * <p>Other services may use only the {@code api} package. What this service may use is listed below and
 * follows Rule 7 in docs/design/high-level/service-boundaries.md.
 */
@ApplicationModule(allowedDependencies = {"shared", "identity::api", "catalog::api", "inventory::api"})
package com.polluxkart.cart;

import org.springframework.modulith.ApplicationModule;
