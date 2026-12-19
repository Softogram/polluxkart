package com.polluxkart;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param appPassword for {@code pk_app}, which the running shop uses. It can change rows but not tables.
 * @param migratorPassword for {@code pk_migrator}, which only database changes use.
 */
@Validated
@ConfigurationProperties("polluxkart.database")
record DatabaseSettings(
    @NotNull
        @Pattern(
            regexp = "jdbc:postgresql://(?!.*password=)\\S+",
            message = "must start with jdbc:postgresql:// and hold no password")
        String url,
    @NotNull Secret appPassword,
    @NotNull Secret migratorPassword) {}
