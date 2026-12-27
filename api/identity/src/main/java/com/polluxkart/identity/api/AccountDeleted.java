package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.time.Instant;

/**
 * A shopper deleted their account (#167), and nobody can sign in with it any more. Whoever keeps something of theirs
 * that no law wants kept deletes it now. It names nobody, because events are kept for a while.
 */
public record AccountDeleted(UserId userId, Instant at) {}
