package com.polluxkart.invoice.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.invoice.api.SellerChanged;
import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.invoice.internal.persistence.StoreSettings;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where admins keep the shop's tax settings, and how shoppers reach the shop (#171). The typed details, the picture of
 * the signature and the contact each have a version of their own, so that one form never lets another overwrite what a
 * second admin typed in meanwhile.
 */
@Service
public class TaxSettingsAdmin {

  private final StoreSettings store;
  private final InvoiceBook invoices;
  private final InvoiceLog log;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  TaxSettingsAdmin(
      StoreSettings store,
      InvoiceBook invoices,
      InvoiceLog log,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.store = store;
    this.invoices = invoices;
    this.log = log;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  public SavedSettings read() {
    return store.read();
  }

  /**
   * @param version of the settings that the admin saw. Somebody else may have changed them since
   * @throws ServiceException {@code invoice_prefix_in_use} when this financial year has invoices with another prefix
   * @throws OptimisticLockingFailureException when they are not at that version any more. Nothing changes then
   */
  public void change(UserId admin, long version, TaxSettings settings) {
    transaction.executeWithoutResult(
        status -> {
          TaxSettings.Saved before = store.hold();
          refuseAnOld(version, before.version());
          List<Change> changes = differences(before.settings(), settings);
          // A save that changes nothing leaves no trace.
          if (changes.isEmpty()) {
            return;
          }
          refuseAPrefixBesideTheYears(settings);
          store.change(settings);
          log.write(admin, AuditedAction.TAX_SETTINGS_CHANGED, changes);
          // The invoice prefix is the only one of them that no page shows.
          if (changes.stream().anyMatch(change -> change.field() != AuditedField.INVOICE_PREFIX)) {
            events.publishEvent(new SellerChanged(clock.instant()));
          }
        });
  }

  /**
   * How shoppers reach the shop, which every page shows beside the seller.
   *
   * @param version of the contact that the admin saw. Somebody else may have changed it since
   * @throws OptimisticLockingFailureException when it is not at that version any more. Nothing changes then
   */
  public void changeContact(UserId admin, long version, Contact contact) {
    transaction.executeWithoutResult(
        status -> {
          Contact.Saved before = store.holdContact();
          refuseAnOld(version, before.version());
          List<Change> changes = differences(before.contact(), contact);
          // A save that changes nothing leaves no trace.
          if (changes.isEmpty()) {
            return;
          }
          store.changeContact(contact);
          log.write(admin, AuditedAction.SELLER_CONTACT_CHANGED, changes);
          events.publishEvent(new SellerChanged(clock.instant()));
        });
  }

  /**
   * The picture of the signature, for a signed-in admin only.
   *
   * @throws ServiceException {@code signature_not_found} while there is none
   */
  public byte[] signature() {
    byte[] jpeg = store.signature();
    if (jpeg == null) {
      throw new ServiceException(InvoiceErrorCode.SIGNATURE_NOT_FOUND, "no signature was uploaded yet");
    }
    return jpeg;
  }

  /**
   * @param version of the signature that the admin saw
   * @throws ServiceException when it is no picture that an invoice can carry
   * @throws OptimisticLockingFailureException when somebody changed the signature since. Nothing changes then
   */
  public void changeSignature(UserId admin, long version, byte[] upload) {
    // Before the transaction, because painting takes a moment and needs no connection to the database.
    byte[] jpeg = SignatureFile.painted(upload);
    String sha256 = sha256Of(jpeg);
    transaction.executeWithoutResult(
        status -> {
          Signature before = store.holdSignature();
          refuseAnOld(version, before.version());
          if (sha256.equals(before.sha256())) {
            return;
          }
          store.changeSignature(jpeg, sha256);
          log.write(
              admin,
              AuditedAction.TAX_SIGNATURE_CHANGED,
              List.of(new Change(AuditedField.SIGNATURE_SHA256, before.sha256(), sha256)));
        });
  }

  /**
   * All invoices of a financial year have the prefix of its first one (#155). Holding the settings keeps the first one
   * from being issued meanwhile.
   */
  private void refuseAPrefixBesideTheYears(TaxSettings settings) {
    var year = FinancialYear.of(clock.instant());
    String inUse = invoices.prefixOf(year);
    if (inUse != null && !inUse.equals(of(settings, Details::prefix))) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_PREFIX_IN_USE, "the invoices of " + year.inShort() + " begin with " + inUse);
    }
  }

  private static void refuseAnOld(long seen, long newest) {
    if (seen != newest) {
      throw new OptimisticLockingFailureException(
          "the page shows version " + seen + ", and the newest is " + newest);
    }
  }

  /** What is different afterwards. Every invoice prints these values, so the log may show them. */
  private static List<Change> differences(TaxSettings before, TaxSettings after) {
    var changes = new ArrayList<Change>();
    add(changes, AuditedField.LEGAL_NAME, of(before, Details::legalName), of(after, Details::legalName));
    add(changes, AuditedField.GSTIN, of(before, Details::gstin), of(after, Details::gstin));
    add(changes, AuditedField.REGISTERED_ADDRESS, of(before, TaxSettingsAdmin::address), of(after, TaxSettingsAdmin::address));
    add(changes, AuditedField.SHOP_STATE, before.state().name(), after.state().name());
    add(changes, AuditedField.INVOICE_PREFIX, of(before, Details::prefix), of(after, Details::prefix));
    return changes;
  }

  /** Every page shows these values, so the log may show them too. */
  private static List<Change> differences(@Nullable Contact before, Contact after) {
    var changes = new ArrayList<Change>();
    add(changes, AuditedField.SUPPORT_EMAIL, before == null ? null : before.supportEmail(), after.supportEmail());
    add(changes, AuditedField.SUPPORT_PHONE, before == null ? null : before.supportPhone(), after.supportPhone());
    add(
        changes,
        AuditedField.GRIEVANCE_OFFICER_NAME,
        before == null ? null : before.grievanceOfficerName(),
        after.grievanceOfficerName());
    add(
        changes,
        AuditedField.GRIEVANCE_OFFICER_DESIGNATION,
        before == null ? null : before.grievanceOfficerDesignation(),
        after.grievanceOfficerDesignation());
    return changes;
  }

  private static void add(
      List<Change> changes, AuditedField field, @Nullable String before, @Nullable String after) {
    if (!Objects.equals(before, after)) {
      changes.add(new Change(field, before, after));
    }
  }

  private static @Nullable String of(TaxSettings settings, Function<Details, String> part) {
    Details details = settings.details();
    return details == null ? null : part.apply(details);
  }

  private static String address(Details details) {
    return Stream.of(details.addressLine1(), details.addressLine2(), details.city() + " " + details.pincode())
        .filter(Objects::nonNull)
        .collect(Collectors.joining(", "));
  }

  private static String sha256Of(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has SHA-256", e);
    }
  }
}
