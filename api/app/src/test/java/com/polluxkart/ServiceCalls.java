package com.polluxkart;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.boot.test.context.TestComponent;

/**
 * Remembers which service a piece of work asks what, through the interfaces of the services, for tests that a
 * checkout with many lines asks no more than one with few. Each call is written with the class that answers, such
 * as {@code Catalog.versions}.
 */
@Aspect
@TestComponent
public class ServiceCalls {

  private final List<String> calls = new CopyOnWriteArrayList<>();

  /**
   * The calls that this causes, in the order they came, also those of the filters of a request. What listeners ask
   * meanwhile, on threads of their own, is left out.
   */
  public List<String> causedBy(Runnable work) {
    calls.clear();
    work.run();
    return List.copyOf(calls);
  }

  @Before("execution(* com.polluxkart.*.api.*Api.*(..))")
  void remember(JoinPoint call) {
    if (ListenerThreads.isOne(Thread.currentThread().getName())) {
      return;
    }
    var method = call.getSignature();
    calls.add(method.getDeclaringType().getSimpleName() + "." + method.getName());
  }
}
