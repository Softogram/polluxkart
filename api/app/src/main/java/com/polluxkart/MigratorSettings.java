package com.polluxkart;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** How the migrate command connects: as {@code pk_migrator}. The running shop never gets this
 * password, so a break-in there cannot change tables. */
@Validated
@ConfigurationProperties("polluxkart.database")
record MigratorSettings(
    @NotNull @Pattern(regexp = DatabaseSettings.ADDRESS, message = DatabaseSettings.ADDRESS_RULE)
        String url,
    @NotNull Secret migratorPassword) {}
