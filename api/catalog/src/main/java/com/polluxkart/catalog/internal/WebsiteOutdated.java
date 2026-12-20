package com.polluxkart.catalog.internal;

import java.util.Set;

/**
 * Shoppers would see something else now, so the website's copies are old.
 *
 * @param tags the names that the website gave to its copies, such as {@code product:galaxy-a56}
 */
public record WebsiteOutdated(Set<String> tags) {}
