package com.polluxkart.invoice.internal.web;

import com.polluxkart.invoice.internal.Contact;
import com.polluxkart.invoice.internal.SellerDetails;
import com.polluxkart.invoice.internal.ShownSeller;
import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.shared.IndianState;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who sells in this shop, which every page for shoppers shows in its footer (#171): the Consumer Protection
 * (E-Commerce) Rules, 2020 ask for the legal name, the address, and the contact of customer care and of the grievance
 * officer (rules 4(2) and 4(4)). Everybody may read it, and the website keeps it for everybody.
 */
@RestController
class SellerController {

  private final SellerDetails details;

  SellerController(SellerDetails details) {
    this.details = details;
  }

  /** Never the invoice prefix, the signature, or what is still missing: those are for admins. */
  @GetMapping("/api/v1/seller")
  Answer readSeller() {
    ShownSeller shown = details.shown();
    return new Answer(shown == null ? null : View.of(shown));
  }

  /**
   * @param seller null until an admin has typed in the details and the contact. A page then shows no seller at all,
   *     never half of one
   */
  record Answer(@Nullable View seller) {}

  /**
   * @param legalName as on the GST certificate, which may differ from the shop's brand
   * @param address the registered one
   */
  record View(
      String legalName, String gstin, AddressView address, CareView customerCare, OfficerView grievanceOfficer) {

    private static View of(ShownSeller shown) {
      Details details = shown.details();
      Contact contact = shown.contact();
      return new View(
          details.legalName(),
          details.gstin(),
          new AddressView(
              details.addressLine1(), details.addressLine2(), details.city(), details.pincode(), shown.state()),
          new CareView(contact.supportEmail(), contact.supportPhone()),
          // The owner is the officer, reached at the email and phone of customer care.
          new OfficerView(
              contact.grievanceOfficerName(),
              contact.grievanceOfficerDesignation(),
              contact.supportEmail(),
              contact.supportPhone()));
    }
  }

  record AddressView(String line1, @Nullable String line2, String city, String pincode, IndianState state) {}

  /** @param phone a mobile number of India, its 10 digits without +91 */
  record CareView(String email, String phone) {}

  /**
   * Who handles complaints.
   *
   * @param designation the officer's job title, such as Proprietor
   * @param phone a mobile number of India, its 10 digits without +91
   */
  record OfficerView(String name, String designation, String email, String phone) {}
}
