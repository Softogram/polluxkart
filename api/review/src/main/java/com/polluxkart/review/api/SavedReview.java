package com.polluxkart.review.api;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One review of a shopper, for the copy of their own data (#166).
 *
 * @param product the id of the product, as catalog calls it
 * @param version the version that they received, such as "Black, 8 GB", or empty
 * @param rating from 1 to 5 stars
 * @param shownAs the name that others see beside it
 * @param rejectionReason why an admin did not publish it, exactly while it is {@code REJECTED}
 * @param publishedAt null while it is not published
 */
public record SavedReview(
    UUID product,
    @Nullable String productName,
    @Nullable String brand,
    String version,
    int rating,
    String title,
    String text,
    String shownAs,
    ReviewStatus status,
    @Nullable RejectionReason rejectionReason,
    Instant writtenAt,
    Instant changedAt,
    @Nullable Instant publishedAt) {}
