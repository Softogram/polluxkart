package com.polluxkart.invoice.internal;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * How shoppers reach the shop, which every page shows beside the seller (#171). The Consumer Protection (E-Commerce)
 * Rules, 2020 ask for the contact of customer care, and for the name, designation and contact of the grievance officer,
 * who handles complaints (rules 4(2) and 4(4)). The officer is reached at the email and phone of customer care: the
 * owner is both.
 *
 * @param supportEmail as the browser's email field takes it
 * @param supportPhone a mobile number of India, its 10 digits without +91
 * @param grievanceOfficerName as printed on the GST certificate
 * @param grievanceOfficerDesignation the officer's job title, such as Proprietor
 */
public record Contact(
    String supportEmail, String supportPhone, String grievanceOfficerName, String grievanceOfficerDesignation) {

  /** The form of a mobile number of India, which the address book takes too. */
  public static final String MOBILE = "[6-9][0-9]{9}";

  public Contact {
    Objects.requireNonNull(supportEmail, "supportEmail");
    Objects.requireNonNull(supportPhone, "supportPhone");
    Objects.requireNonNull(grievanceOfficerName, "grievanceOfficerName");
    Objects.requireNonNull(grievanceOfficerDesignation, "grievanceOfficerDesignation");
  }

  /**
   * @param contact null until an admin has typed it in. All four fields come together
   * @param version to send back with a change
   */
  public record Saved(@Nullable Contact contact, long version) {}
}
