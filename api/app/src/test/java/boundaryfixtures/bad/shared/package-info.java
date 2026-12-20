/** Breaks one rule: it depends on a service. */
@ApplicationModule(allowedDependencies = {})
package boundaryfixtures.bad.shared;

import org.springframework.modulith.ApplicationModule;
