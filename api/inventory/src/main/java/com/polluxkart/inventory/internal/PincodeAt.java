package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;
import org.jspecify.annotations.Nullable;

/**
 * A pincode of the directory, and where it is.
 *
 * @param point null when the directory gives no point for it, so that no circle covers it
 */
public record PincodeAt(String pincode, String district, IndianState state, @Nullable Point point) {}
