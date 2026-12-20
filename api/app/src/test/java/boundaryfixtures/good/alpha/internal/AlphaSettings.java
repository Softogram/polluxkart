package boundaryfixtures.good.alpha.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("polluxkart.alpha")
record AlphaSettings(String name) {}
