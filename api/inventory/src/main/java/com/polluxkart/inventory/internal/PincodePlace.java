package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;

/** Where a pincode is: its district, written as people write it, and its state, which is its zone. */
public record PincodePlace(String district, IndianState state) {}
