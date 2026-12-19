package boundaryfixtures.bad.alpha.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("polluxkart.alpha")
record SettingsWithoutValidation(String name) {}
