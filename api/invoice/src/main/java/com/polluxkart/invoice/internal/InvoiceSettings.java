package com.polluxkart.invoice.internal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the PDFs of the invoices are stored. They hold names and addresses, so this is never the place of the pictures
 * of products, which everybody may read.
 *
 * @param store {@code s3://ap-south-1/name-of-the-private-bucket}, or on your own machine a folder, such as {@code
 *     file:///invoices}
 */
@Validated
@ConfigurationProperties("polluxkart.invoice")
public record InvoiceSettings(
    @NotNull
        @Pattern(
            regexp = "s3://[a-z]{2}(-[a-z]+)+-[0-9]/[a-z0-9][a-z0-9.-]+|file:///.+",
            message = "must look like s3://ap-south-1/bucket")
        String store) {

  URI storeAddress() {
    return URI.create(store);
  }
}
