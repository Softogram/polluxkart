package com.polluxkart.inventory.internal;

import java.util.UUID;

/**
 * One delivery area as the database keeps it.
 *
 * @param everywhereElse the last area, which answers for every pincode that no other area covers
 * @param version counts the changes, so that two admins cannot overwrite each other without noticing
 */
public record DeliveryArea(UUID id, boolean everywhereElse, long version, AreaContent content) {}
