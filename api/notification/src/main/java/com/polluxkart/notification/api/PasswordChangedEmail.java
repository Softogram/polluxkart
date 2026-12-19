package com.polluxkart.notification.api;

import java.time.Instant;

/** Tells somebody that their password was changed, in case it was not they who did it. */
public record PasswordChangedEmail(Instant changedAt) {}
