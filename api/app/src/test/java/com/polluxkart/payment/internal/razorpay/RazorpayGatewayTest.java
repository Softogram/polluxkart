package com.polluxkart.payment.internal.razorpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.GatewayFailure;
import com.polluxkart.payment.internal.GatewayFailure.Kind;
import com.polluxkart.payment.internal.PaymentGateway.ProviderOrder;
import com.polluxkart.payment.internal.PaymentGateway.ProviderPayment;
import com.polluxkart.payment.internal.PaymentGateway.ProviderRefund;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.Secret;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

/**
 * The adapter for Razorpay, against the stand-in and against a small server of the test that answers what Razorpay
 * never should (#138). The ids are those of the test plan, docs/design/test/issue-138-create-razorpay-payment.md.
 */
@ExtendWith(OutputCaptureExtension.class)
class RazorpayGatewayTest {

  private static final Money AMOUNT = new Money(2_999_900);

  private HttpServer server;

  @AfterEach
  void stopTheServer() {
    if (server != null) {
      server.stop(0);
    }
    TransactionSynchronizationManager.setActualTransactionActive(false);
  }

  /** G1: an order for exactly the amount, with the attempt as its receipt and the order's number as a note. */
  @Test
  void createsAnOrderForExactlyTheAmount() {
    UUID receipt = UUID.randomUUID();

    ProviderOrder made = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET)
        .createOrder(AMOUNT, receipt, "PK2612-00042");

    assertThat(made.id()).matches("order_[A-Za-z0-9]{14}");
    assertThat(made.amount()).isEqualTo(AMOUNT);
    // The stand-in refuses a field that Razorpay does not know, and a request without the right keys.
    JsonNode kept = RazorpayStandIn.api("GET", "/v1/orders/" + made.id(), null).json();
    assertThat(kept.required("amount").asLong()).isEqualTo(AMOUNT.paise());
    assertThat(kept.required("currency").asString()).isEqualTo("INR");
    assertThat(kept.required("receipt").asString()).isEqualTo(receipt.toString());
    assertThat(kept.required("notes").propertyNames()).containsExactly("order_number");
    assertThat(kept.required("notes").required("order_number").asString()).isEqualTo("PK2612-00042");
  }

  /** G2: inside an open transaction it refuses to call, and Razorpay gets nothing. */
  @Test
  void refusesToCallInsideATransaction() {
    UUID receipt = UUID.randomUUID();
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);
    TransactionSynchronizationManager.setActualTransactionActive(true);

    assertThatThrownBy(() -> gateway.createOrder(AMOUNT, receipt, "PK2612-00042"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");

    TransactionSynchronizationManager.setActualTransactionActive(false);
    assertThat(RazorpayStandIn.api("GET", "/v1/orders?receipt=" + receipt, null).json().required("count").asInt())
        .isZero();
  }

  /** G3: a wrong secret is refused, and logged with the status and Razorpay's code, never with the secret. */
  @Test
  void aWrongSecretIsRefusedAndNeverLogged(CapturedOutput output) {
    String wrong = "a-wrong-secret-that-must-not-show";
    var lines = new ListAppender<ILoggingEvent>();
    var log = (Logger) LoggerFactory.getLogger(RazorpayGateway.class);
    lines.start();
    log.addAppender(lines);
    try {
      assertThatThrownBy(
              () -> gateway(RazorpayStandIn.address(), wrong).createOrder(AMOUNT, UUID.randomUUID(), "PK2612-00042"))
          .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.REFUSED))
          .hasMessageNotContaining(wrong);
    } finally {
      log.detachAppender(lines);
    }

    assertThat(lines.list).hasSize(1);
    ILoggingEvent line = lines.list.get(0);
    var said = new HashMap<String, Object>();
    line.getKeyValuePairs().forEach(pair -> said.put(pair.key, pair.value));
    assertThat(line.getLevel()).isEqualTo(Level.ERROR);
    assertThat(said)
        .containsEntry("event", "razorpay_refused")
        .containsEntry("failure", "REFUSED")
        .containsEntry("status", 401)
        .containsEntry("razorpay_code", "BAD_REQUEST_ERROR")
        .doesNotContainKey("razorpay_description");
    assertThat(said.toString()).doesNotContain(wrong).doesNotContain("Authentication failed");
    assertThat(output).doesNotContain(wrong);
  }

  /** G4: an answer that is not what was asked is a failure, never an order. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"id\":\"order_Qs9vE2kXb1T0aZ\",\"amount\":100,\"currency\":\"INR\",\"status\":\"created\",\"receipt\":\"%s\"}",
        "{\"id\":\"order_Qs9vE2kXb1T0aZ\",\"amount\":2999900,\"currency\":\"USD\",\"status\":\"created\",\"receipt\":\"%s\"}",
        "{\"id\":\"order_Qs9vE2kXb1T0aZ\",\"amount\":2999900,\"currency\":\"INR\",\"status\":\"paid\",\"receipt\":\"%s\"}",
        "{\"id\":\"pay_Qs9vE2kXb1T0aZ\",\"amount\":2999900,\"currency\":\"INR\",\"status\":\"created\",\"receipt\":\"%s\"}",
        "{\"id\":\"order_Qs9vE2kXb1T0aZ\",\"amount\":2999900,\"currency\":\"INR\",\"status\":\"created\",\"receipt\":\"another\"}",
        "{\"amount\":2999900,\"currency\":\"INR\",\"status\":\"created\",\"receipt\":\"%s\"}",
        "[\"%s\"]",
        "not JSON %s",
        ""
      })
  void anAnswerThatIsNotWhatWasAskedIsAFailure(String answer) throws IOException {
    UUID receipt = UUID.randomUUID();
    String address = answering(answer.formatted(receipt));

    assertThatThrownBy(() -> gateway(address, RazorpayStandIn.KEY_SECRET).createOrder(AMOUNT, receipt, "PK2612-00042"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
  }

  /** G5: nobody at the address is a failure to reach Razorpay, within the time to connect. */
  @Test
  void nobodyAtTheAddressIsUnreachable() {
    long started = System.nanoTime();

    assertThatThrownBy(
            () -> gateway("http://127.0.0.1:1", RazorpayStandIn.KEY_SECRET).createOrder(AMOUNT, UUID.randomUUID(), "PK2612-00042"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNREACHABLE));
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
  }

  /** G6: an answer that sends the request to another address is not followed, so the key never goes there. */
  @Test
  void aRedirectIsNotFollowed() throws IOException {
    var reached = new AtomicInteger();
    var elsewhere = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    elsewhere.createContext(
        "/",
        exchange -> {
          reached.incrementAndGet();
          exchange.getRequestBody().readAllBytes();
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    elsewhere.start();
    try {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext(
          "/",
          exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange
                .getResponseHeaders()
                .add("Location", "http://127.0.0.1:" + elsewhere.getAddress().getPort() + "/v1/orders");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
          });
      server.start();
      String address = "http://127.0.0.1:" + server.getAddress().getPort();

      assertThatThrownBy(
              () -> gateway(address, RazorpayStandIn.KEY_SECRET).createOrder(AMOUNT, UUID.randomUUID(), "PK2612-00042"))
          .isInstanceOfSatisfying(
              GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
      assertThat(reached).hasValue(0);
    } finally {
      elsewhere.stop(0);
    }
  }

  /** G7 of #139, G1 of #142: a payment, as Razorpay has it, in each state that one can have. */
  @ParameterizedTest
  @CsvSource({
    "captured,CAPTURED",
    "authorized,AUTHORIZED",
    "refunded,REFUNDED",
    "pending,PENDING",
    "failed,FAILED"
  })
  void fetchesAPaymentAsRazorpayHasIt(String outcome, ProviderPayment.State state) {
    boolean refunded = outcome.equals("refunded");
    String order = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();
    String payment =
        RazorpayStandIn.pay(order, Map.of("outcome", refunded ? "captured" : outcome, "amount", 100, "currency", "USD"))
            .required("payment")
            .required("id")
            .asString();
    if (refunded) {
      RazorpayStandIn.api("POST", "/v1/payments/" + payment + "/refund", Map.of());
    }

    ProviderPayment found = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET).fetchPayment(payment);

    assertThat(found).isEqualTo(new ProviderPayment(payment, order, 100, "USD", state, createdAtOf(payment)));
  }

  /** A1 of #143: the moment at which Razorpay created a payment, from which it counts its time to capture. */
  @Test
  void readsWhenRazorpayCreatedAPayment() throws IOException {
    String address =
        answering(
            """
            {"id":"pay_Qs9vE2kXb1T0aZ","order_id":"order_Qs9vE2kXb1T0aZ","amount":100,"currency":"INR",\
            "created_at":1766570000,"status":"authorized"}""");

    assertThat(gateway(address, RazorpayStandIn.KEY_SECRET).fetchPayment("pay_Qs9vE2kXb1T0aZ").createdAt())
        .isEqualTo(Instant.parse("2025-12-24T09:53:20Z"));
  }

  /** A2 of #143: a payment without a moment of creation that the shop can read is no payment. */
  @ParameterizedTest
  @ValueSource(
      strings = {"", ",'created_at':null", ",'created_at':'1766570000'", ",'created_at':-1", ",'created_at':1.5"})
  void aPaymentWithoutAReadableMomentOfCreationIsAFailure(String created) throws IOException {
    String payment =
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'currency':'INR'"
            + created
            + ",'status':'captured'}";
    var fetching = gateway(answering(payment.replace('\'', '"')), RazorpayStandIn.KEY_SECRET);
    var listing =
        gateway(
            answering(("{'entity':'collection','count':1,'items':[" + payment + "]}").replace('\'', '"')),
            RazorpayStandIn.KEY_SECRET);

    assertThatThrownBy(() -> fetching.fetchPayment("pay_Qs9vE2kXb1T0aZ"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
    assertThatThrownBy(() -> listing.paymentsOf("order_Qs9vE2kXb1T0aZ"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
  }

  /** G7 of #139, G1 of #142: only a payment whose money went to the shop counts as taken. */
  @Test
  void onlyCapturedAndRefundedMoneyWasTaken() {
    assertThat(ProviderPayment.State.values())
        .filteredOn(ProviderPayment.State::taken)
        .containsExactly(ProviderPayment.State.CAPTURED, ProviderPayment.State.REFUNDED);
  }

  /** G2 of #142: every payment of one of Razorpay's orders, in each state, and none for an order nobody paid. */
  @Test
  void listsEveryPaymentOfAnOrder() {
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);
    String order = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();
    String untouched = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();

    assertThat(gateway.paymentsOf(order)).isEmpty();

    String failed = paymentOf(order, Map.of("outcome", "failed"));
    String pending = paymentOf(order, Map.of("outcome", "pending"));
    String captured = paymentOf(order, Map.of("outcome", "captured", "amount", 100, "currency", "USD"));

    assertThat(gateway.paymentsOf(order))
        .containsExactlyInAnyOrder(
            new ProviderPayment(
                failed, order, AMOUNT.paise(), "INR", ProviderPayment.State.FAILED, createdAtOf(failed)),
            new ProviderPayment(
                pending, order, AMOUNT.paise(), "INR", ProviderPayment.State.PENDING, createdAtOf(pending)),
            new ProviderPayment(captured, order, 100, "USD", ProviderPayment.State.CAPTURED, createdAtOf(captured)));
    assertThat(gateway.paymentsOf(untouched)).isEmpty();
  }

  /** G3 of #142: an answer that this shop does not understand is a failure, never a list. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{'entity':'collection','count':1,'items':[{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_AnotherOne0000','amount':100,'currency':'INR','created_at':1766570000,'status':'captured'}]}",
        "{'entity':'collection','count':1,'items':[{'id':'Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'currency':'INR','created_at':1766570000,'status':'captured'}]}",
        "{'entity':'collection','count':1,'items':[{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':'100','currency':'INR','created_at':1766570000,'status':'captured'}]}",
        "{'entity':'collection','count':1,'items':[{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'currency':'INR','created_at':1766570000,'status':'settled'}]}",
        "{'entity':'collection','count':1,'items':['captured']}",
        "{'entity':'collection','count':1,'items':{'id':'pay_Qs9vE2kXb1T0aZ'}}",
        "{'entity':'collection','count':0}",
        "['captured']",
        "not JSON",
        ""
      })
  void anAnswerThatIsNoListOfPaymentsIsAFailure(String answer) throws IOException {
    String address = answering(answer.replace('\'', '"'));

    assertThatThrownBy(() -> gateway(address, RazorpayStandIn.KEY_SECRET).paymentsOf("order_Qs9vE2kXb1T0aZ"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
  }

  /** G4 of #142: it only reads, so a busy Razorpay or a lost connection is asked again, at most three times. */
  @Test
  void aListIsAskedForAgainWhenRazorpayIsBusyOrTheConnectionIsLost() {
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);
    String order = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();
    String pending = paymentOf(order, Map.of("outcome", "pending"));
    try {
      RazorpayStandIn.fault("GET", "/v1/orders/" + order + "/payments", Map.of("status", 500, "times", 1));
      RazorpayStandIn.fault("GET", "/v1/orders/" + order + "/payments", Map.of("drop", true, "times", 1));

      assertThat(gateway.paymentsOf(order)).extracting(ProviderPayment::id).containsExactly(pending);

      RazorpayStandIn.fault("GET", "/v1/orders/" + order + "/payments", Map.of("status", 503, "times", 3));

      assertThatThrownBy(() -> gateway.paymentsOf(order))
          .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.BUSY));
      // The three tries took every fault, so the next question is answered.
      assertThat(gateway.paymentsOf(order)).hasSize(1);
    } finally {
      RazorpayStandIn.answerAgain();
    }
  }

  /** G8 of #139: an answer that this shop does not understand is a failure, never a payment. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{'id':'pay_AnotherOne0000','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'currency':'INR','created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':null,'amount':100,'currency':'INR','created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':'100','currency':'INR','created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100.5,'currency':'INR','created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','currency':'INR','created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'created_at':1766570000,'status':'captured'}",
        "{'id':'pay_Qs9vE2kXb1T0aZ','order_id':'order_Qs9vE2kXb1T0aZ','amount':100,'currency':'INR','created_at':1766570000,'status':'settled'}",
        "['captured']",
        "not JSON",
        ""
      })
  void anAnswerThatIsNoPaymentIsAFailure(String answer) throws IOException {
    String address = answering(answer.replace('\'', '"'));

    assertThatThrownBy(() -> gateway(address, RazorpayStandIn.KEY_SECRET).fetchPayment("pay_Qs9vE2kXb1T0aZ"))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
  }

  /** G9, G10 of #139: neither inside a transaction nor for what is no payment's id is anything asked. */
  @Test
  void refusesToFetchInsideATransactionOrWithoutAnId() {
    // Nobody is at this address, so a request would be a GatewayFailure.
    var gateway = gateway("http://127.0.0.1:1", RazorpayStandIn.KEY_SECRET);
    for (String id : new String[] {"", "pay_", "order_Qs9vE2kXb1T0aZ", "pay_../../v1/orders", "pay_Qs9vE2kXb1T0aZ?"}) {
      assertThatThrownBy(() -> gateway.fetchPayment(id)).as(id).isInstanceOf(IllegalArgumentException.class);
    }
    TransactionSynchronizationManager.setActualTransactionActive(true);

    assertThatThrownBy(() -> gateway.fetchPayment("pay_Qs9vE2kXb1T0aZ"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");
  }

  /** G5, G6 of #142: neither inside a transaction nor for what is no order's id is anything asked. */
  @Test
  void refusesToListInsideATransactionOrWithoutAnId() {
    // Nobody is at this address, so a request would be a GatewayFailure.
    var gateway = gateway("http://127.0.0.1:1", RazorpayStandIn.KEY_SECRET);
    for (String id :
        new String[] {"", "order_", "pay_Qs9vE2kXb1T0aZ", "order_../../v1/payments", "order_Qs9vE2kXb1T0aZ/x"}) {
      assertThatThrownBy(() -> gateway.paymentsOf(id)).as(id).isInstanceOf(IllegalArgumentException.class);
    }
    TransactionSynchronizationManager.setActualTransactionActive(true);

    assertThatThrownBy(() -> gateway.paymentsOf("order_Qs9vE2kXb1T0aZ"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");
  }

  // ------------------------------------------------------------------------------------------------ refunds (#145)

  /** A1 of #145: the amount, a normal refund and the receipt in the body, the key in the header. */
  @Test
  void asksForARefundWithItsIdAsKeyAndReceipt() {
    String payment = capturedPayment();
    UUID refund = UUID.randomUUID();

    ProviderRefund made = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET)
        .refund(payment, new Money(100_000), refund);

    assertThat(made.id()).matches("rfnd_[A-Za-z0-9]{14}");
    assertThat(made.razorpayPaymentId()).isEqualTo(payment);
    assertThat(made.paise()).isEqualTo(100_000);
    assertThat(made.currency()).isEqualTo("INR");
    assertThat(made.state()).isEqualTo(ProviderRefund.State.PROCESSED);
    assertThat(made.receipt()).isEqualTo(refund.toString());
    assertThat(RazorpayStandIn.refunds(payment))
        .singleElement()
        .satisfies(
            kept -> {
              assertThat(kept.path("idempotency_key").asString()).isEqualTo(refund.toString());
              assertThat(kept.path("speed_requested").asString()).isEqualTo("normal");
              assertThat(kept.path("notes").isEmpty()).isTrue();
            });
  }

  /** A2 of #145: the same refund again is the same refund, and Razorpay has one. */
  @Test
  void theSameRefundAgainIsTheSameRefund() {
    String payment = capturedPayment();
    UUID refund = UUID.randomUUID();
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);

    String first = gateway.refund(payment, new Money(100_000), refund).id();

    assertThat(gateway.refund(payment, new Money(100_000), refund).id()).isEqualTo(first);
    assertThat(RazorpayStandIn.refunds(payment)).hasSize(1);
  }

  /** A3 of #145: 409 is Razorpay at work on the key: busy, asked again, and never a refusal. */
  @Test
  void aConflictIsBusyAndAskedAgain() {
    String payment = capturedPayment();
    UUID refund = UUID.randomUUID();
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);
    RazorpayStandIn.api(
        "POST", "/v1/payments/" + payment + "/refund", Map.of("amount", 200), Map.of("X-Refund-Idempotency", refund.toString()));

    assertThatThrownBy(() -> gateway.refund(payment, new Money(100_000), refund))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.BUSY));
    assertThat(RazorpayStandIn.refunds(payment)).hasSize(1);
  }

  /** A4 of #145: what Razorpay refuses is refused. */
  @Test
  void aRefundOfMoneyThatWasNotTakenIsRefused() {
    String order = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();
    String authorized = paymentOf(order, Map.of("outcome", "authorized"));

    assertThatThrownBy(
            () -> gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET)
                .refund(authorized, new Money(100_000), UUID.randomUUID()))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.REFUSED));
    assertThat(RazorpayStandIn.refunds(authorized)).isEmpty();
  }

  /** A5 of #145: an answer that is not the refund asked for, or not of a form that this shop reads, is a failure. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100000,'currency':'INR','status':'refunded','receipt':'%s'}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100001,'currency':'INR','status':'processed','receipt':'%s'}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aY','amount':100000,'currency':'INR','status':'processed','receipt':'%s'}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100000,'currency':'INR','status':'processed','receipt':'another'}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100000,'currency':'INR','status':'processed','receipt':null}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100000,'currency':'USD','status':'processed','receipt':'%s'}",
        "{'id':'rfnd_short','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':100000,'currency':'INR','status':'processed','receipt':'%s'}",
        "{'id':'rfnd_Qs9vE2kXb1T0aZ','payment_id':'pay_Qs9vE2kXb1T0aZ','amount':'100000','currency':'INR','status':'processed','receipt':'%s'}",
        "['processed']",
        "not JSON",
        ""
      })
  void anAnswerThatIsNotTheRefundAskedForIsAFailure(String answer) throws IOException {
    UUID refund = UUID.randomUUID();
    String address = answering(answer.replace('\'', '"').formatted(refund));

    assertThatThrownBy(
            () -> gateway(address, RazorpayStandIn.KEY_SECRET).refund("pay_Qs9vE2kXb1T0aZ", new Money(100_000), refund))
        .isInstanceOfSatisfying(GatewayFailure.class, failure -> assertThat(failure.kind()).isEqualTo(Kind.UNEXPECTED));
  }

  /** A6 of #145: the refunds of a payment, as many as Razorpay lists at once, and one refund by its id. */
  @Test
  void readsTheRefundsOfAPaymentAndOneRefund() throws IOException {
    String payment = capturedPayment();
    var gateway = gateway(RazorpayStandIn.address(), RazorpayStandIn.KEY_SECRET);
    RazorpayStandIn.control("PUT", "/_stub/payments/" + payment + "/refunds-begin", Map.of("status", "pending"));
    ProviderRefund first = gateway.refund(payment, new Money(100_000), UUID.randomUUID());
    ProviderRefund second = gateway.refund(payment, new Money(200_000), UUID.randomUUID());

    assertThat(gateway.refundsOf(payment)).containsExactlyInAnyOrder(first, second);
    assertThat(gateway.fetchRefund(first.id())).isEqualTo(first);
    assertThat(first.state()).isEqualTo(ProviderRefund.State.PENDING);
    RazorpayStandIn.control("POST", "/_stub/refunds/" + first.id() + "/settle", Map.of("status", "failed"));
    assertThat(gateway.fetchRefund(first.id()).state()).isEqualTo(ProviderRefund.State.FAILED);

    var asked = new AtomicReference<String>();
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          asked.set(exchange.getRequestURI().toString());
          byte[] body = "{\"entity\":\"collection\",\"count\":0,\"items\":[]}".getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    assertThat(gateway("http://127.0.0.1:" + server.getAddress().getPort(), RazorpayStandIn.KEY_SECRET)
            .refundsOf("pay_Qs9vE2kXb1T0aZ"))
        .isEmpty();
    assertThat(asked.get()).isEqualTo("/v1/payments/pay_Qs9vE2kXb1T0aZ/refunds?count=100");
  }

  /** A7 of #145: neither inside a transaction nor for what is no payment's or refund's id is anything asked. */
  @Test
  void refusesToAskAboutRefundsInsideATransactionOrWithoutAnId() {
    // Nobody is at this address, so a request would be a GatewayFailure.
    var gateway = gateway("http://127.0.0.1:1", RazorpayStandIn.KEY_SECRET);
    for (String id : new String[] {"", "pay_", "rfnd_Qs9vE2kXb1T0aZ", "pay_../../v1/orders", "pay_Qs9vE2kXb1T0aZ?"}) {
      assertThatThrownBy(() -> gateway.refund(id, new Money(100), UUID.randomUUID()))
          .as(id)
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> gateway.refundsOf(id)).as(id).isInstanceOf(IllegalArgumentException.class);
    }
    for (String id : new String[] {"", "rfnd_", "pay_Qs9vE2kXb1T0aZ", "rfnd_../../v1/orders"}) {
      assertThatThrownBy(() -> gateway.fetchRefund(id)).as(id).isInstanceOf(IllegalArgumentException.class);
    }
    TransactionSynchronizationManager.setActualTransactionActive(true);

    assertThatThrownBy(() -> gateway.refund("pay_Qs9vE2kXb1T0aZ", new Money(100), UUID.randomUUID()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");
    assertThatThrownBy(() -> gateway.refundsOf("pay_Qs9vE2kXb1T0aZ"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");
    assertThatThrownBy(() -> gateway.fetchRefund("rfnd_Qs9vE2kXb1T0aZ"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");
  }

  private static String capturedPayment() {
    String order = RazorpayStandIn.order(AMOUNT.paise()).required("id").asString();
    return paymentOf(order, Map.of("outcome", "captured"));
  }

  private static String paymentOf(String order, Map<String, ?> choice) {
    return RazorpayStandIn.pay(order, choice).required("payment").required("id").asString();
  }

  /** When the stand-in created the payment, as it says it. */
  private static Instant createdAtOf(String payment) {
    return Instant.ofEpochSecond(
        RazorpayStandIn.api("GET", "/v1/payments/" + payment, null).json().required("created_at").asLong());
  }

  private static RazorpayGateway gateway(String address, String secret) {
    return new RazorpayGateway(
        new RazorpaySettings(
            "test",
            address,
            RazorpayStandIn.KEY_ID,
            new Secret(secret),
            new Secret(RazorpayStandIn.WEBHOOK_SECRET),
            Duration.ofSeconds(2),
            Duration.ofSeconds(2)));
  }

  /** A server on this machine that answers every request with 200 and this text. */
  private String answering(String text) throws IOException {
    var said = new AtomicReference<>(text.getBytes(StandardCharsets.UTF_8));
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          byte[] body = said.get();
          exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
          if (body.length > 0) {
            exchange.getResponseBody().write(body);
          }
          exchange.close();
        });
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }
}
