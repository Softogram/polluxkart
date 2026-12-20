package com.polluxkart.notification.internal;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.EncryptionKey;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param transport which mail service takes the emails, and where it is: {@code smtp://localhost:1025} for
 *     the fake inbox, or {@code ses://ap-south-1/123456789012/bounces} for Amazon's. That is the region,
 *     and the account and name of the queue that says which emails bounced. It belongs to the same setting,
 *     because Amazon stops a sender who does not listen
 * @param sender the address that the emails come from
 * @param contentKey encrypts the emails that wait in the database
 */
@Validated
@ConfigurationProperties("polluxkart.notification")
public record NotificationSettings(
    @NotNull
        @Pattern(
            regexp = "ses://[a-z]+(-[a-z0-9]+)+/[0-9]{12}/[A-Za-z0-9_-]{1,80}|smtp://[a-z0-9.-]+:[0-9]{1,5}",
            message = "must look like ses://ap-south-1/123456789012/bounces or smtp://localhost:1025")
        String transport,
    @NotNull EmailAddress sender,
    @NotNull EncryptionKey contentKey) {}
