package com.polluxkart.media.internal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where pictures are stored, and where shoppers see them.
 *
 * @param store {@code s3://ap-south-1/name-of-the-bucket}, or on your own machine a folder, such as {@code
 *     file:///pictures}
 * @param address what stands before the name of a file, such as {@code https://media.polluxkart.com}. On
 *     your own machine it is a part of the shop, such as {@code /pictures}
 */
@Validated
@ConfigurationProperties("polluxkart.media")
public record MediaSettings(
    @NotNull
        @Pattern(
            regexp = "s3://[a-z]{2}(-[a-z]+)+-[0-9]/[a-z0-9][a-z0-9.-]+|file:///.+",
            message = "must look like s3://ap-south-1/bucket")
        String store,
    @NotNull
        @Pattern(
            regexp = "https://[a-z0-9.-]+|/[a-z]+",
            message = "must look like https://media.example.com")
        String address) {

  URI storeAddress() {
    return URI.create(store);
  }
}
