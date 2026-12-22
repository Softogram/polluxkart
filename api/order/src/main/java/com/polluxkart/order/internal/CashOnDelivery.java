package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.CashRules;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where admins set the rule of cash on delivery. The quote reads it anew for every question, and the database counts
 * open cash orders against it when it saves an order, so a change counts from that moment on.
 */
@Service
public class CashOnDelivery {

  private final CashRules rules;
  private final OrderLog log;
  private final TransactionTemplate transaction;

  CashOnDelivery(CashRules rules, OrderLog log, PlatformTransactionManager transactions) {
    this.rules = rules;
    this.log = log;
    this.transaction = new TransactionTemplate(transactions);
  }

  public CashRule.Saved rule() {
    return rules.read();
  }

  /**
   * @param version of the rule that the admin saw. Somebody else may have changed it since
   * @throws OptimisticLockingFailureException when the rule is not at that version any more. Nothing changes then
   */
  public void change(UserId admin, long version, CashRule rule) {
    transaction.executeWithoutResult(
        status -> {
          CashRule.Saved before = rules.hold();
          if (before.version() != version) {
            throw new OptimisticLockingFailureException(
                "the form shows version " + version + ", and the newest is " + before.version());
          }
          // A save that changes nothing leaves no trace.
          if (before.rule().equals(rule)) {
            return;
          }
          rules.change(rule);
          // What was different afterwards: one part, two or all three.
          CashRule was = before.rule();
          var changes = new ArrayList<Change>();
          if (!was.mostTotal().equals(rule.mostTotal())) {
            changes.add(
                new Change(
                    AuditedField.CASH_MOST_TOTAL_PAISE,
                    String.valueOf(was.mostTotal().paise()),
                    String.valueOf(rule.mostTotal().paise())));
          }
          if (was.openOrdersMost() != rule.openOrdersMost()) {
            changes.add(
                new Change(
                    AuditedField.CASH_OPEN_ORDERS_MOST,
                    String.valueOf(was.openOrdersMost()),
                    String.valueOf(rule.openOrdersMost())));
          }
          if (!was.fee().equals(rule.fee())) {
            changes.add(
                new Change(
                    AuditedField.CASH_FEE_PAISE,
                    String.valueOf(was.fee().paise()),
                    String.valueOf(rule.fee().paise())));
          }
          log.write(admin, AuditedAction.CASH_ON_DELIVERY_RULE_CHANGED, changes.toArray(Change[]::new));
        });
  }
}
