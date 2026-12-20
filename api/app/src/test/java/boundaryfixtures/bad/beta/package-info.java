/** Breaks one rule: it uses alpha's private code. */
@ApplicationModule(allowedDependencies = {"alpha::api"})
package boundaryfixtures.bad.beta;

import org.springframework.modulith.ApplicationModule;
