package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.DeliveryFeeRules;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where admins set the rule of the delivery fee. The quote reads it anew for every question, so a change counts from
 * the next quote on, and nothing keeps the old rule.
 */
@Service
public class DeliveryFees {

  private final DeliveryFeeRules rules;
  private final OrderLog log;
  private final TransactionTemplate transaction;

  DeliveryFees(DeliveryFeeRules rules, OrderLog log, PlatformTransactionManager transactions) {
    this.rules = rules;
    this.log = log;
    this.transaction = new TransactionTemplate(transactions);
  }

  public DeliveryFeeRule.Saved rule() {
    return rules.read();
  }

  /**
   * @param version of the rule that the admin saw. Somebody else may have changed it since
   * @throws OptimisticLockingFailureException when the rule is not at that version any more. Nothing changes then
   */
  public void change(UserId admin, long version, DeliveryFeeRule rule) {
    transaction.executeWithoutResult(
        status -> {
          DeliveryFeeRule.Saved before = rules.hold();
          if (before.version() != version) {
            throw new OptimisticLockingFailureException(
                "the form shows version " + version + ", and the newest is " + before.version());
          }
          // A save that changes nothing leaves no trace.
          if (before.rule().equals(rule)) {
            return;
          }
          rules.change(rule);
          // What was different afterwards: one part, or both.
          var changes = new ArrayList<Change>();
          if (!before.rule().fee().equals(rule.fee())) {
            changes.add(
                new Change(AuditedField.DELIVERY_FEE_PAISE, paiseOf(before.rule().fee()), paiseOf(rule.fee())));
          }
          if (!Objects.equals(before.rule().freeFrom(), rule.freeFrom())) {
            changes.add(
                new Change(
                    AuditedField.FREE_DELIVERY_FROM_PAISE,
                    paiseOf(before.rule().freeFrom()),
                    paiseOf(rule.freeFrom())));
          }
          log.write(admin, AuditedAction.DELIVERY_FEE_CHANGED, changes.toArray(Change[]::new));
        });
  }

  private static @Nullable String paiseOf(@Nullable Money money) {
    return money == null ? null : String.valueOf(money.paise());
  }
}
