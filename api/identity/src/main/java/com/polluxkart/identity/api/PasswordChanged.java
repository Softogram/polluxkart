package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.time.Instant;

/** Somebody has a new password. The old one no longer works. */
public record PasswordChanged(UserId userId, Instant changedAt) {}
