package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;

/**
 * A district of a state, as the directory names it, with how many pincodes it has.
 *
 * @param name such as "Lucknow"
 */
public record DistrictCount(IndianState state, String name, int pincodes) {}
