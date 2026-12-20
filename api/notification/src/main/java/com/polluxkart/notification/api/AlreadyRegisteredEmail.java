package com.polluxkart.notification.api;

/**
 * Tells somebody with an account that their address was entered again in the form for new accounts. The
 * website says the same to everybody who fills in that form, so this email is the only place where the
 * truth can stand.
 */
public record AlreadyRegisteredEmail() {}
