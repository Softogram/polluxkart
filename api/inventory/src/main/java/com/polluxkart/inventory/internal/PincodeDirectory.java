package com.polluxkart.inventory.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.inventory.api.DirectoryImport;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.persistence.Pincodes;
import java.time.Clock;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Brings in the India Post directory of pincodes from a file that somebody downloaded. It is safe to run
 * twice: it compares before it writes, so the same file a second time changes no row.
 */
@Service
class PincodeDirectory implements PincodeDirectoryApi {

  private final Pincodes pincodes;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  PincodeDirectory(
      Pincodes pincodes,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.pincodes = pincodes;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  @Override
  public DirectoryImport importDirectory(String file) {
    DirectoryFile.Read read = DirectoryFile.read(file);
    if (read.missingColumn() != null) {
      return DirectoryImport.without(read.missingColumn(), pincodes.count(), pincodes.withoutPoint());
    }
    // In one transaction: the good rows come in completely, or not at all.
    return transaction.execute(
        status -> {
          pincodes.holdForImport();
          Map<String, PincodePlace> before = pincodes.all();
          Map<String, PincodePlace> added = new TreeMap<>();
          Map<String, PincodePlace> changed = new TreeMap<>();
          read.places()
              .forEach(
                  (pincode, place) -> {
                    PincodePlace known = before.get(pincode);
                    if (known == null) {
                      added.put(pincode, place);
                      return;
                    }
                    // Without a point in the file, the pincode keeps its own.
                    PincodePlace now = place.withPointOf(known);
                    if (!known.equals(now)) {
                      changed.put(pincode, now);
                    }
                  });
          pincodes.add(added);
          pincodes.change(changed);
          int unchanged = read.places().size() - added.size() - changed.size();
          int inShop = before.size() + added.size();
          var report =
              new DirectoryImport(
                  null,
                  read.rows(),
                  read.places().size(),
                  added.size(),
                  changed.size(),
                  unchanged,
                  before.size() - changed.size() - unchanged,
                  inShop,
                  pincodes.withoutPoint(),
                  read.refused().stream().limit(DirectoryImport.NAMED).toList(),
                  read.refused().size());
          // A run that changes nothing leaves no trace.
          if (report.changedAnything()) {
            events.publishEvent(
                AuditEntry.now(
                    clock,
                    Actor.operator(),
                    AuditedAction.PINCODES_IMPORTED,
                    null,
                    new Change(
                        AuditedField.PINCODES, String.valueOf(before.size()), String.valueOf(inShop)),
                    new Change(AuditedField.PINCODES_CHANGED, null, String.valueOf(changed.size()))));
          }
          return report;
        });
  }
}
