package com.polluxkart.catalog.internal;

import java.util.UUID;

/**
 * @param slug the last part of its web address, which never changes
 * @param version counts the changes, so that nobody undoes what they have not seen
 */
public record Brand(UUID id, String slug, long version, String name) {}
