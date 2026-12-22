package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.AccountData;
import com.polluxkart.identity.api.DataExportApi;
import com.polluxkart.identity.api.DataExported;
import com.polluxkart.identity.api.DataRequestStatus;
import com.polluxkart.identity.internal.persistence.Addresses;
import com.polluxkart.identity.internal.persistence.Authenticators;
import com.polluxkart.identity.internal.persistence.Consents;
import com.polluxkart.identity.internal.persistence.DataRequests;
import com.polluxkart.identity.internal.persistence.ResetLinks;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Described;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Identity's part of a shopper's copy of their data, and the record of each request. The file itself is made
 * while the shopper waits and never kept, so the record is all that stays.
 */
@Service
class AccountExport implements DataExportApi {

  /** The days of the limit are days in India, where the shop and its shoppers are. */
  static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  private final DataRequests requests;
  private final Users users;
  private final Addresses addresses;
  private final Sessions sessions;
  private final ResetLinks links;
  private final Authenticators authenticators;
  private final Consents consents;
  private final AuditTrail audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final TransactionTemplate oneMoment;
  private final Clock clock;

  AccountExport(
      DataRequests requests,
      Users users,
      Addresses addresses,
      Sessions sessions,
      ResetLinks links,
      Authenticators authenticators,
      Consents consents,
      AuditTrail audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.requests = requests;
    this.users = users;
    this.addresses = addresses;
    this.sessions = sessions;
    this.links = links;
    this.authenticators = authenticators;
    this.consents = consents;
    this.audit = audit;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.oneMoment = new TransactionTemplate(transactions);
    oneMoment.setReadOnly(true);
    oneMoment.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    this.clock = clock;
  }

  @Override
  public UUID begin(UserId user) {
    return Objects.requireNonNull(
        transaction.execute(
            status -> {
              // Two requests of one account wait for each other here, so a sixth never slips through.
              requests.holdAccount(user);
              Instant now = clock.instant();
              Instant today = now.atZone(INDIA).toLocalDate().atStartOfDay(INDIA).toInstant();
              if (requests.exportsSince(user, today) >= MOST_A_DAY) {
                throw new ServiceException(
                    IdentityErrorCode.TOO_MANY_EXPORTS,
                    "user " + user.value() + " has asked for " + MOST_A_DAY + " copies today");
              }
              return requests.addExport(user, now);
            }));
  }

  /** Every table at the same moment, so an address that changes meanwhile is in it as it was or as it is. */
  @Override
  public AccountData accountOf(UserId user, UUID answering) {
    return Objects.requireNonNull(
        oneMoment.execute(
            status -> {
              Described account =
                  users
                      .describe(user.value())
                      .orElseThrow(() -> new IllegalStateException("no account " + user.value()));
              return new AccountData(
                  user,
                  new EmailAddress(account.email()),
                  account.name(),
                  account.role(),
                  account.status().equals("ACTIVE"),
                  account.joinedAt(),
                  account.hasPassword(),
                  account.hasGoogle(),
                  authenticators.setUpSince(user).orElse(null),
                  addresses.keptOf(user),
                  sessions.signedInOf(user, account.role()),
                  links.openOf(user),
                  consents.of(user).stream()
                      .map(
                          consent ->
                              new AccountData.Consent(
                                  consent.purpose(),
                                  consent.policyVersion(),
                                  consent.grantedAt(),
                                  consent.withdrawnAt()))
                      .toList(),
                  requests.of(user).stream()
                      .filter(request -> !request.id().equals(answering))
                      .map(
                          request ->
                              new AccountData.DataRequest(
                                  request.askedAt(), request.answeredAt(), request.status()))
                      .toList());
            }));
  }

  @Override
  public void finish(UserId user, UUID request) {
    transaction.executeWithoutResult(
        status -> {
          Instant now = clock.instant();
          mustBeOpen(requests.answer(user, request, DataRequestStatus.DONE, now), user, request);
          audit.ownerDid(AuditedAction.USER_DATA_EXPORTED, user);
          events.publishEvent(new DataExported(user, request, now));
        });
  }

  @Override
  public void fail(UserId user, UUID request) {
    transaction.executeWithoutResult(
        status ->
            mustBeOpen(
                requests.answer(user, request, DataRequestStatus.FAILED, clock.instant()),
                user,
                request));
  }

  /** A request is answered once, and only by its own account. */
  private static void mustBeOpen(boolean answered, UserId user, UUID request) {
    if (!answered) {
      throw new IllegalStateException(
          "user " + user.value() + " has no request " + request + " that is being made");
    }
  }
}
