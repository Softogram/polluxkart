package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.sample.api.SampleApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = PolluxKartApplication.class)
@Import(ServiceCallGuardTest.Setup.class)
class ServiceCallGuardTest {

  @Autowired private SampleApi sample;
  @Autowired private PlatformTransactionManager transactions;

  @Test
  void aCallOutsideATransactionGoesThrough() {
    // The service opens its own transaction, which must not count as the caller's.
    assertThat(sample.reserve("key-1")).isEqualTo("reserved key-1 in its own transaction: true");
  }

  @Test
  void aCallInsideATransactionIsRefused() {
    var caller = new TransactionTemplate(transactions);

    assertThatThrownBy(() -> caller.execute(status -> sample.reserve("key-1")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("TransactionalSample.reserve")
        .hasMessageContaining("open transaction");
  }

  @Test
  void aCallerThatSuspendsItsTransactionGoesThrough() {
    var outer = new TransactionTemplate(transactions);
    var suspended = new TransactionTemplate(transactions);
    suspended.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);

    String result =
        outer.execute(status -> suspended.execute(inner -> sample.reserve("key-1")));

    assertThat(result).startsWith("reserved key-1");
  }

  static class TransactionalSample implements SampleApi {
    @Override
    @Transactional
    public String reserve(String key) {
      return "reserved %s in its own transaction: %s"
          .formatted(key, TransactionSynchronizationManager.isActualTransactionActive());
    }
  }

  @EnableTransactionManagement
  static class Setup {
    @Bean
    SampleApi sampleApi() {
      return new TransactionalSample();
    }

    @Bean
    PlatformTransactionManager transactionManager() {
      return new TransactionsWithoutADatabase();
    }
  }

  /** Opens and closes transactions as Spring expects, with nothing behind them. */
  static class TransactionsWithoutADatabase extends AbstractPlatformTransactionManager {
    private static final ThreadLocal<Boolean> OPEN = ThreadLocal.withInitial(() -> false);

    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
      return OPEN.get();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
      OPEN.set(true);
    }

    @Override
    protected Object doSuspend(Object transaction) {
      OPEN.set(false);
      return true;
    }

    @Override
    protected void doResume(Object transaction, Object suspended) {
      OPEN.set(true);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {}

    @Override
    protected void doRollback(DefaultTransactionStatus status) {}

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
      OPEN.set(false);
    }
  }
}
