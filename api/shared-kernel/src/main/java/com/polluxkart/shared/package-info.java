/**
 * The few types that mean the same thing in every service.
 *
 * <p>Every service depends on this package, so a type added here needs a dated entry in
 * docs/platform/decisions.md first.
 */
@ApplicationModule(allowedDependencies = {})
package com.polluxkart.shared;

import org.springframework.modulith.ApplicationModule;
