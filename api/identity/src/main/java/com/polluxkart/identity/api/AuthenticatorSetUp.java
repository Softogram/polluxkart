package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.time.Instant;

/** An admin has an app now that shows the codes. Without it, nobody can open their admin area. */
public record AuthenticatorSetUp(UserId userId, Instant setUpAt) {}
