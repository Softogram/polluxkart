package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.shared.OrderId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.AsyncTaskExecutor;

/**
 * The two helpers that count what a page asks for leave out the listeners of earlier events. Those work on threads of
 * their own, and on a slow machine still while the test reads its page.
 */
@IntegrationTest
class CountingTest {

  @Autowired private Statements statements;
  @Autowired private ServiceCalls calls;
  @Autowired private InvoiceApi invoices;

  /** Where the listeners run. */
  @Autowired private AsyncTaskExecutor applicationTaskExecutor;

  @Test
  void aListenerThatAsksTheDatabaseMeanwhileDoesNotCount() {
    assertThat(statements.causedBy(this::ask, "invoice")).isEqualTo(1);
    assertThat(statements.causedBy(this::askWhileAListenerAsksToo, "invoice")).isEqualTo(1);
  }

  @Test
  void aListenerThatAsksAServiceMeanwhileDoesNotCount() {
    assertThat(calls.causedBy(this::askWhileAListenerAsksToo)).containsExactly("Invoices.invoicesOf");
  }

  private void askWhileAListenerAsksToo() {
    CompletableFuture<?> listener = applicationTaskExecutor.submitCompletable(this::ask);
    ask();
    listener.join();
  }

  private void ask() {
    assertThat(invoices.invoicesOf(List.of(new OrderId(UUID.randomUUID())))).isEmpty();
  }
}
