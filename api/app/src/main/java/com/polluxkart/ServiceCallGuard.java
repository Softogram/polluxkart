package com.polluxkart;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Refuses a call to another service while the caller has a database transaction open.
 *
 * <p>Today both services share one database, so the called service would silently join the caller's
 * transaction, and the caller's rollback would undo work the other service already reported as done. On
 * separate servers that could never happen. Failing at once keeps the two cases the same.
 *
 * <p>It runs before the transaction the called service opens for itself, which would otherwise be mistaken
 * for the caller's. It is not at the very highest precedence, because Spring's own interceptor that tells
 * an aspect which call it is looking at has to run first.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class ServiceCallGuard {

  @Before("execution(* com.polluxkart.*.api.*Api.*(..))")
  void refuseInsideATransaction(JoinPoint call) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      var method = call.getSignature();
      throw new IllegalStateException(
          "%s.%s was called inside an open transaction. Finish the transaction first, then call the other service."
              .formatted(method.getDeclaringType().getSimpleName(), method.getName()));
    }
  }
}
