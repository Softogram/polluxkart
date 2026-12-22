package com.polluxkart.identity.api;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What identity keeps about one person, for their copy of it. It never holds a hash, a key or Google's
 * number for the person.
 *
 * @param name what they want to be called, or null when they have not said it
 * @param open false when an admin closed the account
 * @param hasPassword false for somebody who only ever signed in with Google
 * @param authenticatorSince since when an admin's app for codes is set up and used, or null
 * @param addresses the default one first
 * @param devices each browser that is signed in, the newest first
 * @param newPasswordLinksUntil when each emailed link to choose a new password stops working, of those not
 *     used yet
 * @param consents every record of what they agreed to, the oldest first
 * @param earlierRequests every earlier request for a copy, the oldest first
 */
public record AccountData(
    UserId account,
    EmailAddress email,
    @Nullable String name,
    Role role,
    boolean open,
    Instant joinedAt,
    boolean hasPassword,
    boolean linkedToGoogle,
    @Nullable Instant authenticatorSince,
    List<KeptAddress> addresses,
    List<SignedInDevice> devices,
    List<Instant> newPasswordLinksUntil,
    List<Consent> consents,
    List<DataRequest> earlierRequests) {

  public AccountData {
    addresses = List.copyOf(addresses);
    devices = List.copyOf(devices);
    newPasswordLinksUntil = List.copyOf(newPasswordLinksUntil);
    consents = List.copyOf(consents);
    earlierRequests = List.copyOf(earlierRequests);
  }

  /** @param isDefault where orders go unless the shopper chooses another */
  public record KeptAddress(DeliveryAddress address, boolean isDefault, Instant savedAt) {}

  /** @param browser such as "Chrome on Android", or null when it did not say */
  public record SignedInDevice(@Nullable String browser, Instant signedInAt, Instant lastUsedAt) {}

  /**
   * One "yes", from its start to its end.
   *
   * @param policyVersion the version of the terms and the privacy policy that stood then
   * @param until when it ended, or null while it holds
   */
  public record Consent(
      ConsentPurpose purpose, String policyVersion, Instant from, @Nullable Instant until) {}

  /** @param answeredAt null while it is being made */
  public record DataRequest(Instant askedAt, @Nullable Instant answeredAt, DataRequestStatus status) {}

  /** Nobody's data belongs into a log. */
  @Override
  public String toString() {
    return "[account data]";
  }
}
