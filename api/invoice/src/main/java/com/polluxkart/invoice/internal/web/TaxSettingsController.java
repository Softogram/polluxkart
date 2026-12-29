package com.polluxkart.invoice.internal.web;

import com.polluxkart.invoice.internal.Contact;
import com.polluxkart.invoice.internal.Gstin;
import com.polluxkart.invoice.internal.SavedSettings;
import com.polluxkart.invoice.internal.Signature;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.invoice.internal.TaxSettingsAdmin;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * What every GST invoice prints about the shop, and the state that decides which GST the checkout charges from the
 * next quote on. An order that was placed keeps its taxes. With how shoppers reach the shop, it is also what every page
 * shows about the seller (#171).
 */
@RestController
@RequestMapping("/api/v1/admin/invoices/settings")
class TaxSettingsController {

  private final TaxSettingsAdmin settings;

  TaxSettingsController(TaxSettingsAdmin settings) {
    this.settings = settings;
  }

  @GetMapping
  View readTaxSettings() {
    return View.of(settings.read());
  }

  /** @param version of the settings that the form showed. 409 when somebody changed them since */
  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeTaxSettings(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @Valid @RequestBody Form form) {
    settings.change(admin, version, form.settings());
  }

  /** For the page of an admin only. No answer of the API may be kept, unless it says so, and this one does not. */
  @GetMapping(path = "/signature", produces = MediaType.IMAGE_JPEG_VALUE)
  byte[] readSignature() {
    return settings.signature();
  }

  /** The browser has made a small JPEG of the picture before. @param version of the signature that the page showed */
  @PutMapping(path = "/signature", consumes = MediaType.IMAGE_JPEG_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeSignature(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @RequestBody byte[] jpeg) {
    settings.changeSignature(admin, version, jpeg);
  }

  /** @param version of the contact that the form showed. 409 when somebody changed it since */
  @PutMapping("/contact")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeSellerContact(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @Valid @RequestBody ContactForm form) {
    settings.changeContact(admin, version, form.contact());
  }

  /**
   * Everything but the state is null until an admin has typed it in.
   *
   * @param version to send back with a change of the fields
   * @param complete an invoice can print all that it must about the shop, the signature included
   * @param contact how shoppers reach the shop, with a version of its own
   * @param shownOnPages every page for shoppers shows who sells: the details and the contact are there. It needs no
   *     signature
   */
  record View(
      IndianState state,
      @Nullable String legalName,
      @Nullable String gstin,
      @Nullable String addressLine1,
      @Nullable String addressLine2,
      @Nullable String city,
      @Nullable String pincode,
      @Nullable String invoicePrefix,
      long version,
      SignatureView signature,
      boolean complete,
      ContactView contact,
      boolean shownOnPages) {

    private static View of(SavedSettings now) {
      TaxSettings settings = now.typed().settings();
      Details typed = settings.details();
      long version = now.typed().version();
      SignatureView signature = SignatureView.of(now.signature());
      ContactView contact = ContactView.of(now.contact());
      boolean shown = now.shown() != null;
      if (typed == null) {
        return new View(
            settings.state(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            version,
            signature,
            now.complete(),
            contact,
            shown);
      }
      return new View(
          settings.state(),
          typed.legalName(),
          typed.gstin(),
          typed.addressLine1(),
          typed.addressLine2(),
          typed.city(),
          typed.pincode(),
          typed.prefix(),
          version,
          signature,
          now.complete(),
          contact,
          shown);
    }
  }

  /**
   * Each field is null until an admin has typed them in, all together.
   *
   * @param supportPhone its 10 digits, without +91
   * @param version to send back with a change of the contact
   */
  record ContactView(
      @Nullable String supportEmail,
      @Nullable String supportPhone,
      @Nullable String grievanceOfficerName,
      @Nullable String grievanceOfficerDesignation,
      long version) {

    private static ContactView of(Contact.Saved saved) {
      Contact contact = saved.contact();
      if (contact == null) {
        return new ContactView(null, null, null, null, saved.version());
      }
      return new ContactView(
          contact.supportEmail(),
          contact.supportPhone(),
          contact.grievanceOfficerName(),
          contact.grievanceOfficerDesignation(),
          saved.version());
    }
  }

  /**
   * @param sha256 changes with the picture. Null while there is none
   * @param version to send back with a new picture
   */
  record SignatureView(@Nullable String sha256, long version) {

    private static SignatureView of(Signature signature) {
      return new SignatureView(signature.sha256(), signature.version());
    }
  }

  /**
   * @param legalName as on the GST certificate
   * @param gstin small letters and spaces are put right
   * @param invoicePrefix 1 to 3 letters and digits, because an invoice number has at most 16 signs
   */
  record Form(
      @NotNull IndianState state,
      @NotNull @Size(max = 100) String legalName,
      @NotNull @Pattern(regexp = Gstin.FORM) String gstin,
      @NotNull @Size(max = 100) String addressLine1,
      @Nullable @Size(max = 100) String addressLine2,
      @NotNull @Size(max = 50) String city,
      @NotNull @Pattern(regexp = "[1-9][0-9]{5}") String pincode,
      @NotNull @Pattern(regexp = TaxSettings.PREFIX) String invoicePrefix) {

    Form {
      legalName = Tidy.text(legalName);
      gstin = inCapitals(gstin);
      addressLine1 = Tidy.text(addressLine1);
      addressLine2 = Tidy.text(addressLine2);
      city = Tidy.text(city);
      pincode = Tidy.digits(pincode);
      invoicePrefix = inCapitals(invoicePrefix);
    }

    private static @Nullable String inCapitals(@Nullable String typed) {
      String text = Tidy.text(typed);
      return text == null ? null : text.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    private TaxSettings settings() {
      return TaxSettings.typed(
          state, new Details(legalName, gstin, addressLine1, addressLine2, city, pincode, invoicePrefix));
    }
  }

  /**
   * How shoppers reach customer care and the grievance officer. The officer is reached at the same email and phone.
   *
   * @param supportPhone a mobile number of India. +91, 0, spaces and hyphens are put right
   * @param grievanceOfficerName as printed on the GST certificate
   * @param grievanceOfficerDesignation such as Proprietor
   */
  record ContactForm(
      @NotNull @Size(max = EmailAddress.LONGEST) @Pattern(regexp = EmailAddress.FORM) String supportEmail,
      @NotNull @Pattern(regexp = Contact.MOBILE) String supportPhone,
      @NotNull @Size(max = 100) String grievanceOfficerName,
      @NotNull @Size(max = 100) String grievanceOfficerDesignation) {

    ContactForm {
      supportEmail = Tidy.text(supportEmail);
      supportPhone = Tidy.mobile(supportPhone);
      grievanceOfficerName = Tidy.text(grievanceOfficerName);
      grievanceOfficerDesignation = Tidy.text(grievanceOfficerDesignation);
    }

    private Contact contact() {
      return new Contact(supportEmail, supportPhone, grievanceOfficerName, grievanceOfficerDesignation);
    }
  }
}
