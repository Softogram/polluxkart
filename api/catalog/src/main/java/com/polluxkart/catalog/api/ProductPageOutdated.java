package com.polluxkart.catalog.api;

/**
 * Shoppers would see something else on the page of this product now, such as a review that is no longer published
 * (#160). Any service that may depend on catalog publishes it in the transaction of its change, and catalog tells the
 * website, as it does for a new price. It belongs to catalog, as {@code AuditEntry} belongs to audit.
 */
public record ProductPageOutdated(ProductId product) {}
