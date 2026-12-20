package com.polluxkart.catalog.internal;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What a shopper reads about, such as "Galaxy A56". What they buy is one of its {@link Sku}s.
 *
 * @param slug the last part of its web address, which never changes
 * @param version goes up with each change
 * @param publishedAt when shoppers saw it for the first time, also when they do not see it now
 */
public record Product(
    UUID id,
    String slug,
    Status status,
    Content content,
    long version,
    @Nullable Instant publishedAt) {

  Product with(Content other) {
    return new Product(id, slug, status, other, version, publishedAt);
  }

  public enum Status {
    /** Only admins see it. */
    DRAFT,
    PUBLISHED,
    /** It was published, and is not sold any more. */
    ARCHIVED
  }

  /**
   * What an admin can change. What is null is not known yet.
   *
   * @param description as it was typed. Only the website knows what its signs mean
   * @param gstRateBps in hundredths of a percent, so 1800 is 18%
   * @param countryOfOrigin its two letters, such as IN. The law wants a filter by country, so it is no free text
   * @param maker name and address of the manufacturer, or of the importer
   * @param pieces how many a shopper gets in one box, which the law wants to be shown
   */
  public record Content(
      String name,
      UUID category,
      UUID brand,
      @Nullable String modelNumber,
      @Nullable String description,
      @Nullable Integer warrantyMonths,
      @Nullable String hsnCode,
      @Nullable Integer gstRateBps,
      @Nullable String countryOfOrigin,
      @Nullable String maker,
      int pieces) {}
}
