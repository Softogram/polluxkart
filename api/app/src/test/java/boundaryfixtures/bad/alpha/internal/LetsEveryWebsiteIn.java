package boundaryfixtures.bad.alpha.internal;

import org.springframework.web.cors.CorsConfiguration;

class LetsEveryWebsiteIn {
  CorsConfiguration everyone() {
    return new CorsConfiguration().applyPermitDefaultValues();
  }
}
