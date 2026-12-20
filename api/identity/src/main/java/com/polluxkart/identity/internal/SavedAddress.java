package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.DeliveryAddress;
import java.util.UUID;

/** An address in the book of a shopper. The id belongs to this place in the book, not to the house. */
public record SavedAddress(UUID id, DeliveryAddress address) {}
