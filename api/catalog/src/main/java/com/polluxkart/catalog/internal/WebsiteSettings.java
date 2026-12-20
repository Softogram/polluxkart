package com.polluxkart.catalog.internal;

import com.polluxkart.shared.Secret;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How we reach the website's server. It keeps copies of what we say, and we tell it when they are old.
 *
 * @param address inside our own network, such as {@code http://web:3000}
 * @param secret the website's REVALIDATE_SECRET, which shows that the news comes from us
 */
@Validated
@ConfigurationProperties("polluxkart.website")
public record WebsiteSettings(
    @NotNull
        @Pattern(
            regexp = "https?://[a-z0-9.-]+(:[0-9]+)?",
            message = "must look like http://web:3000")
        String address,
    @NotNull Secret secret) {}
