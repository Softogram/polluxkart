package com.polluxkart.identity.internal.google;

import com.polluxkart.shared.EmailAddress;

/**
 * Somebody who has just signed in at Google.
 *
 * @param subject Google's number for them. It never changes and never belongs to anybody else.
 * @param email an address that Google has confirmed at some time
 * @param runsTheAddress Google also handles the emails of this address, so it is theirs today. Another one,
 *     such as one of an employer, may belong to somebody else by now.
 */
public record GoogleProfile(String subject, EmailAddress email, boolean runsTheAddress) {}
