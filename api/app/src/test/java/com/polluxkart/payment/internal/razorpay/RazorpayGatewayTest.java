package com.polluxkart.payment.internal.razorpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.GatewayFailure;
import com.polluxkart.payment.internal.GatewayFailure.Kind;
import com.polluxkart.payment.internal.PaymentGateway.ProviderOrder;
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
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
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

  private static RazorpayGateway gateway(String address, String secret) {
    return new RazorpayGateway(
        new RazorpaySettings(
            "test", address, RazorpayStandIn.KEY_ID, new Secret(secret), Duration.ofSeconds(2), Duration.ofSeconds(2)));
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
