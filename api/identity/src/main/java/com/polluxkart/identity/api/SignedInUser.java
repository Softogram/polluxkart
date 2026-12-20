package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;

public record SignedInUser(UserId id, Role role) {}
