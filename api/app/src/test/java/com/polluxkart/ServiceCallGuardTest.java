package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.sample.api.SampleApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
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

  static class Setup {
    @Bean
    SampleApi sampleApi() {
      return new TransactionalSample();
    }
  }
}
