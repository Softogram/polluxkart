/** Breaks one rule: it uses a service it did not declare. */
@ApplicationModule(allowedDependencies = {})
package boundaryfixtures.bad.gamma;

import org.springframework.modulith.ApplicationModule;
