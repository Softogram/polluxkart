package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;

/**
 * @param needsCode an admin who has entered the password and not the code from their phone yet. They may
 *     do nothing but that
 */
public record SignedInUser(UserId id, Role role, boolean needsCode) {}
