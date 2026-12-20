package com.polluxkart;

import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Refuses an event of ours that is published without a transaction. Nothing would write it down, no
 * listener would run, and nobody would notice: not the missing email, and not the missing audit entry.
 */
@Component
class LostEventGuard implements ApplicationListener<PayloadApplicationEvent<?>> {

  @Override
  public void onApplicationEvent(PayloadApplicationEvent<?> event) {
    Class<?> type = event.getPayload().getClass();
    if (type.getName().startsWith("com.polluxkart.")
        && !TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          type.getSimpleName() + " was published without a transaction, and would be lost");
    }
  }
}
