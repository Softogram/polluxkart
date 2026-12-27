package com.polluxkart;

import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.identity.api.ConfirmDeletion;
import com.polluxkart.identity.api.DeletionProof;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.order.api.LeavingShoppersApi;
import com.polluxkart.order.api.UnfinishedOrder;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Deletes a shopper's account, one service after the other (#167). Identity may not ask order whether something is
 * under way (Rule 7), so the program does, and adds no rule of its own.
 *
 * <p>No transaction is open here: each service opens its own. Whatever stops between two steps leaves an account that
 * works as before, and what follows the deletion in other services follows from its event.
 */
@Component
class AccountDeletions {

  private final AccountDeletionApi identity;
  private final LeavingShoppersApi orders;

  AccountDeletions(AccountDeletionApi identity, LeavingShoppersApi orders) {
    this.identity = identity;
    this.orders = orders;
  }

  /** What the page shows before anybody presses anything. */
  Outlook outlookFor(UserId user, SessionToken session) {
    DeletionProof proof = identity.proofFor(user, session);
    return new Outlook(proof, orders.unfinishedOf(user));
  }

  /** The proof comes first, so that an open browser learns nothing here and closes nothing. */
  void delete(ConfirmDeletion asked) {
    identity.confirm(asked);
    orders.letGo(asked.user());
    identity.delete(asked.user());
  }

  record Outlook(DeletionProof confirmWith, List<UnfinishedOrder> orders) {}
}
