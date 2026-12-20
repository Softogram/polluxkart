package com.polluxkart.identity.internal;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A browser in which somebody is signed in.
 *
 * @param browser such as "Chrome on Android", or null when it did not say
 * @param current whether it is the one that asks
 */
public record Device(
    UUID id, @Nullable String browser, Instant signedInAt, Instant lastUsedAt, boolean current) {}
