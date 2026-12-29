package com.polluxkart.order.internal;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionSystemException;

/**
 * The shop's transactions, but a transaction of the caller's ends undone, as if the database went away at its very
 * end: everything that it wrote is gone, and the caller is told. For the tests of an action whose transaction fails
 * after it wrote everything (#401, #402).
 */
final class FailingAtTheEnd implements PlatformTransactionManager {

  private final PlatformTransactionManager real;

  FailingAtTheEnd(PlatformTransactionManager real) {
    this.real = real;
  }

  @Override
  public TransactionStatus getTransaction(@Nullable TransactionDefinition definition) {
    return real.getTransaction(definition);
  }

  @Override
  public void commit(TransactionStatus status) {
    real.rollback(status);
    throw new TransactionSystemException("the database went away at the end of the transaction");
  }

  @Override
  public void rollback(TransactionStatus status) {
    real.rollback(status);
  }
}
