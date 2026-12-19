package com.polluxkart;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** How the running shop connects: as {@code pk_app}, which can change rows but not tables. */
@Validated
@ConfigurationProperties("polluxkart.database")
record DatabaseSettings(
    @NotNull @Pattern(regexp = DatabaseSettings.ADDRESS, message = DatabaseSettings.ADDRESS_RULE)
        String url,
    @NotNull Secret appPassword) {

  static final String ADDRESS = "jdbc:postgresql://(?!.*password=)\\S+";
  static final String ADDRESS_RULE = "must start with jdbc:postgresql:// and hold no password";
}
