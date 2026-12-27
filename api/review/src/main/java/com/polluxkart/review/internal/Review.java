package com.polluxkart.review.internal;

import com.polluxkart.review.api.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A review with the version that its writer received.
 *
 * @param version such as "Black, 8 GB", or empty
 * @param publishedAt exactly while it is published
 */
public record Review(
    UUID id,
    UUID product,
    ReviewContent content,
    String version,
    ReviewStatus status,
    Instant writtenAt,
    Instant changedAt,
    @Nullable Instant publishedAt) {}
