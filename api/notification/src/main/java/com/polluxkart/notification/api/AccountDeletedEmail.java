package com.polluxkart.notification.api;

import java.time.Instant;

/** The last email of an account: that it is deleted, what stays and why, in case it was not they who did it (#167). */
public record AccountDeletedEmail(Instant deletedAt) {}
