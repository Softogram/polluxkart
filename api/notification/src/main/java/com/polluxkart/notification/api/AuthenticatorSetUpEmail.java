package com.polluxkart.notification.api;

import java.time.Instant;

/** Tells an admin that an app shows codes for their account now, in case it was not they who set it up. */
public record AuthenticatorSetUpEmail(Instant setUpAt) {}
