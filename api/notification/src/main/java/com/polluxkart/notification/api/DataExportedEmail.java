package com.polluxkart.notification.api;

import java.time.Instant;

/** Tells somebody that a copy of their data was downloaded, in case it was not they who did it. */
public record DataExportedEmail(Instant downloadedAt) {}
