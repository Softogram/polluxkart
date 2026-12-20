package com.polluxkart.identity.internal;

import com.polluxkart.shared.EncryptionKey;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param authenticatorKey encrypts what the apps of the admins know. With another one, every admin has to
 *     set up the app again.
 */
@Validated
@ConfigurationProperties("polluxkart.identity")
public record IdentitySettings(@NotNull EncryptionKey authenticatorKey) {}
