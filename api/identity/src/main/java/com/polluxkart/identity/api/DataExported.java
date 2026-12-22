package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.UUID;

/** A shopper downloaded a copy of their data. For identity itself, so that the email is written after the answer. */
public record DataExported(UserId userId, UUID request, Instant at) {}
