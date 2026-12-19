package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;

/** Somebody confirmed their address and has an account from now on. */
public record UserRegistered(UserId userId) {}
