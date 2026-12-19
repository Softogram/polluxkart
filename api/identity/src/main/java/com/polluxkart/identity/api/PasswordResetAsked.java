package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import org.jspecify.annotations.Nullable;

/**
 * Somebody filled in the form "Forgot your password?".
 *
 * @param userId null when no account has the address. The event is published all the same, because an
 *     answer that came sooner would tell a stranger that there is no account.
 */
public record PasswordResetAsked(@Nullable UserId userId) {}
