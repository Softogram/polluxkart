package com.polluxkart;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param publicUrl the address people type to open the shop, which goes into links in emails. Only a
 *     developer's own machine may do without https.
 */
@Validated
@ConfigurationProperties("polluxkart.site")
record SiteSettings(
    @NotNull
        @Pattern(
            regexp = "(https://[a-z0-9.-]+|http://localhost)(:[0-9]+)?",
            message = "must look like https://example.com, with nothing after the name")
        String publicUrl) {}
