package com.polluxkart.payment;

import static com.polluxkart.payment.RazorpayStandIn.KEY_ID;
import static com.polluxkart.payment.RazorpayStandIn.WEBHOOK_SECRET;
import static com.polluxkart.payment.RazorpayStandIn.address;
import static com.polluxkart.payment.RazorpayStandIn.api;
import static com.polluxkart.payment.RazorpayStandIn.control;
import static com.polluxkart.payment.RazorpayStandIn.events;
import static com.polluxkart.payment.RazorpayStandIn.order;
import static com.polluxkart.payment.RazorpayStandIn.pay;
import static com.polluxkart.payment.RazorpayStandIn.send;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/**
 * What a test can make the stand-in do: answer with failures, send its webhooks again, late, at once or
 * wrongly signed, and play Razorpay's window. And that it takes no other keys than its own.
 */
class RazorpayStandInControlsTest {

  @AfterEach
  void putEverythingBack() {
    control("DELETE", "/_stub/faults", null);
    control("PUT", "/_stub/sink", Map.of("status", 200));
  }

  // ---------------------------------------------------------------------------------------- keys

  @Test
  void onlyItsOwnTestKeyOpensTheApi() {
    String wrong = Base64.getEncoder().encodeToString((KEY_ID + ":another").getBytes(StandardCharsets.UTF_8));
    String live = Base64.getEncoder().encodeToString("rzp_live_AAAAAAAAAAAAAA:x".getBytes(StandardCharsets.UTF_8));
    for (var headers : List.of(Map.<String, String>of(), Map.of("Authorization", "Basic " + wrong), Map.of("Authorization", "Bearer x"))) {
      var answer = send("GET", "/v1/orders/order_AAAAAAAAAAAAAA", null, headers);
      assertThat(answer.status()).as(headers.toString()).isEqualTo(401);
      assertThat(answer.json().path("error").path("code").asString()).isEqualTo("BAD_REQUEST_ERROR");
      assertThat(answer.error()).isEqualTo("Authentication failed");
    }
    var answer = send("GET", "/v1/orders/order_AAAAAAAAAAAAAA", null, Map.of("Authorization", "Basic " + live));
    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.error()).isEqualTo("The stand-in for Razorpay never takes a live key");
  }

  @Test
  void itNeverStartsWithALiveKey() throws Exception {
    for (String key : List.of("rzp_live_AAAAAAAAAAAAAA", "AAAAAAAAAAAAAA")) {
      // One that started anyway would listen for ever: timeout stops it, with its own exit code of 124.
      var started =
          RazorpayStandIn.SERVER.execInContainer(
              "timeout", "10", "env", "RAZORPAY_KEY_ID=" + key, "PORT=8071", "node", "/stub/stand-in.mjs");
      assertThat(started.getExitCode()).as(key).isEqualTo(1);
      assertThat(started.getStderr()).contains("never a live one");
    }
    var health = control("GET", "/_stub/health", null);
    assertThat(health.path("key_id").asString()).isEqualTo(KEY_ID);
    assertThat(health.path("webhooks").asString()).isEqualTo("held");
  }

  // ---------------------------------------------------------------------------------------- faults

  @ParameterizedTest(name = "{0}")
  @CsvSource({"500, SERVER_ERROR", "502, GATEWAY_ERROR", "503, SERVER_ERROR", "504, GATEWAY_ERROR", "429, BAD_REQUEST_ERROR"})
  void theNextCallFailsAsAskedAndTheOneAfterWorks(int status, String code) {
    control("POST", "/_stub/faults", Map.of("method", "POST", "path", "/v1/orders", "status", status));

    var failed = api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR"));
    assertThat(failed.status()).isEqualTo(status);
    assertThat(failed.json().path("error").path("code").asString()).isEqualTo(code);
    assertThat(failed.json().path("error").path("source").asString()).isEqualTo("NA");
    assertThat(api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR")).status()).isEqualTo(200);
  }

  @Test
  void aFaultForOnePaymentLeavesOthersAlone() {
    String mine = RazorpayStandInTest.capturedPayment(100);
    String other = RazorpayStandInTest.capturedPayment(100);
    control("POST", "/_stub/faults", Map.of("method", "GET", "path", "/v1/payments/" + mine, "status", 500, "times", 2));

    assertThat(api("GET", "/v1/payments/" + other, null).status()).isEqualTo(200);
    assertThat(api("GET", "/v1/payments/" + mine + "/refunds", null).status()).isEqualTo(200);
    assertThat(api("GET", "/v1/payments/" + mine, null).status()).isEqualTo(500);
    assertThat(api("GET", "/v1/payments/" + mine, null).status()).isEqualTo(500);
    assertThat(api("GET", "/v1/payments/" + mine, null).status()).isEqualTo(200);
  }

  @Test
  void aFaultForOneMethodLeavesTheOthersAlone() {
    control("POST", "/_stub/faults", Map.of("method", "POST", "path", "/v1/orders", "status", 500));

    // The list of orders by their receipt has the same path, and another method.
    assertThat(api("GET", "/v1/orders?receipt=nobody-has-it", null).status()).isEqualTo(200);
    assertThat(api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR")).status()).isEqualTo(500);
  }

  @Test
  void aStarStandsForOnePartOfThePath() {
    String paymentId = RazorpayStandInTest.capturedPayment(100);
    control("POST", "/_stub/faults", Map.of("method", "POST", "path", "/v1/payments/*/refund", "status", 502));

    assertThat(api("GET", "/v1/payments/" + paymentId, null).status()).isEqualTo(200);
    assertThat(api("POST", "/v1/payments/" + paymentId + "/refund", Map.of()).status()).isEqualTo(502);
    assertThat(RazorpayStandIn.refunds(paymentId)).isEmpty();
  }

  @Test
  void aSlowAnswerOutlastsAClientThatWaitsLess() {
    String paymentId = RazorpayStandInTest.capturedPayment(100);
    control("POST", "/_stub/faults", Map.of("method", "GET", "path", "/v1/payments/" + paymentId, "delay_ms", 1500));
    var impatient =
        HttpRequest.newBuilder(URI.create(address() + "/v1/payments/" + paymentId))
            .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                (KEY_ID + ":" + RazorpayStandIn.KEY_SECRET).getBytes(StandardCharsets.UTF_8)))
            .timeout(Duration.ofMillis(500))
            .build();

    assertThatThrownBy(() -> HttpClient.newHttpClient().send(impatient, BodyHandlers.ofString()))
        .isInstanceOf(HttpTimeoutException.class);

    // A delay without a status answers as usual, late.
    control("POST", "/_stub/faults", Map.of("method", "GET", "path", "/v1/payments/" + paymentId, "delay_ms", 800));
    long started = System.nanoTime();
    assertThat(api("GET", "/v1/payments/" + paymentId, null).status()).isEqualTo(200);
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(800));
  }

  @Test
  void aDroppedConnectionGetsNoAnswerAtAll() {
    String paymentId = RazorpayStandInTest.capturedPayment(100);
    // Java's HttpClient sends a GET once more by itself when the connection closes without an answer.
    control("POST", "/_stub/faults", Map.of("method", "GET", "path", "/v1/payments/" + paymentId, "drop", true, "times", 2));
    var request =
        HttpRequest.newBuilder(URI.create(address() + "/v1/payments/" + paymentId)).timeout(Duration.ofSeconds(5)).build();

    assertThatThrownBy(() -> HttpClient.newHttpClient().send(request, BodyHandlers.ofString()))
        .isInstanceOf(IOException.class)
        .isNotInstanceOf(HttpTimeoutException.class);
  }

  @Test
  void faultsAreForgottenWhenATestSaysSo() {
    control("POST", "/_stub/faults", Map.of("method", "POST", "path", "/v1/orders", "status", 500, "times", 3));
    control("DELETE", "/_stub/faults", null);

    assertThat(api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR")).status()).isEqualTo(200);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          no method                | {"path":"/v1/orders","status":500}
          not Razorpay's API       | {"method":"GET","path":"/_stub/health","status":500}
          a status it cannot send  | {"method":"GET","path":"/v1/orders","status":418}
          no times                 | {"method":"GET","path":"/v1/orders","status":500,"times":0}
          """)
  void aFaultThatTheStandInCannotPlayIsRefused(String what, String body) {
    assertThat(send("POST", "/_stub/faults", body, Map.of()).status()).isEqualTo(400);
  }

  // ---------------------------------------------------------------------------------------- webhooks

  @Test
  void heldEventsAreSentOnlyWhenATestSaysSo() {
    String paymentId = RazorpayStandInTest.capturedPayment(100);
    JsonNode captured = events(paymentId).get(1);
    assertThat(captured.path("webhooks").asString()).isEqualTo("held");
    assertThat(captured.path("deliveries")).isEmpty();

    JsonNode sent = control("POST", "/_stub/events/" + captured.path("id").asString() + "/send", Map.of());
    assertThat(sent.path("deliveries")).hasSize(1);
    assertThat(sent.path("deliveries").get(0).path("status").asInt()).isEqualTo(200);

    assertThat(sink(captured)).hasSize(1);
    JsonNode arrived = sink(captured).getFirst();
    assertThat(arrived.path("event").asString()).isEqualTo("payment.captured");
    assertThat(arrived.path("body").asString()).isEqualTo(captured.path("body").asString());
    assertThat(arrived.path("signature").asString()).isEqualTo(captured.path("signature").asString());
    assertThat(arrived.path("content_type").asString()).isEqualTo("application/json");
    assertThat(arrived.path("user_agent").asString()).isEqualTo("Razorpay-Webhook/v1");
    assertThat(Hmac.verifies(WEBHOOK_SECRET, bytes(arrived), arrived.path("signature").asString())).isTrue();
  }

  @Test
  void anOrderWhoseEventsGoAutomaticallySendsEachOnceInOrder() {
    // The shop takes 300 milliseconds for each, so events that wait for each other arrive that far apart.
    control("PUT", "/_stub/sink", Map.of("status", 200, "delay_ms", 300));
    String orderId = order(100).path("id").asString();
    control("PUT", "/_stub/orders/" + orderId + "/webhooks", Map.of("webhooks", "auto"));
    String paymentId = pay(orderId, Map.of()).path("payment").path("id").asString();

    List<JsonNode> events = events(paymentId);
    for (JsonNode event : events) {
      await().atMost(Duration.ofSeconds(10)).until(() -> sink(event).size() == 1);
    }
    var times = events.stream().map(event -> Instant.parse(sink(event).get(0).path("at").asString())).toList();
    for (int i = 1; i < times.size(); i++) {
      assertThat(Duration.between(times.get(i - 1), times.get(i))).isGreaterThanOrEqualTo(Duration.ofMillis(250));
    }
    // Each was answered with 200, so none is sent again, which would happen a second later.
    await().during(Duration.ofMillis(1500)).atMost(Duration.ofSeconds(3))
        .until(() -> events.stream().allMatch(event -> sink(event).size() == 1));
  }

  @Test
  void oneEventIsSentAgainAndAgain() {
    JsonNode event = events(RazorpayStandInTest.capturedPayment(100)).get(1);

    JsonNode sent = control("POST", "/_stub/events/" + event.path("id").asString() + "/send", Map.of("times", 3));
    assertThat(sent.path("deliveries")).hasSize(3);
    assertThat(sink(event)).hasSize(3)
        .extracting(each -> each.path("event_id").asString()).containsOnly(event.path("id").asString());
  }

  @Test
  void oneEventIsSentTenTimesAtTheSameMoment() {
    JsonNode event = events(RazorpayStandInTest.capturedPayment(100)).get(1);
    // The shop takes half a second for each, so ten one after the other would take five.
    control("PUT", "/_stub/sink", Map.of("status", 200, "delay_ms", 500));
    long started = System.nanoTime();

    JsonNode sent = control("POST", "/_stub/events/" + event.path("id").asString() + "/send", Map.of("times", 10, "at_once", true));
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(2500));
    assertThat(sent.path("deliveries")).hasSize(10).allSatisfy(delivery -> assertThat(delivery.path("status").asInt()).isEqualTo(200));
    var arrived = sink(event);
    assertThat(arrived).hasSize(10);
    assertThat(arrived).extracting(each -> each.path("body").asString()).containsOnly(event.path("body").asString());
  }

  @Test
  void eventsGoInWhateverOrderATestSendsThem() {
    List<JsonNode> events = events(RazorpayStandInTest.capturedPayment(100));
    for (JsonNode event : events.reversed()) {
      control("POST", "/_stub/events/" + event.path("id").asString() + "/send", Map.of());
    }

    var times = events.stream().map(event -> sink(event).get(0).path("at").asString()).toList();
    assertThat(times.reversed()).isSorted();
  }

  @Test
  void anEventCanComeLateOrWronglySigned() {
    JsonNode event = events(RazorpayStandInTest.capturedPayment(100)).get(1);
    long started = System.nanoTime();

    JsonNode sent =
        control("POST", "/_stub/events/" + event.path("id").asString() + "/send", Map.of("delay_ms", 1000, "signature", "wrong"));
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(1000));
    assertThat(sent.path("deliveries").get(0).path("signature").asString()).isEqualTo("wrong");

    JsonNode arrived = sink(event).get(0);
    assertThat(arrived.path("body").asString()).isEqualTo(event.path("body").asString());
    assertThat(Hmac.verifies(WEBHOOK_SECRET, bytes(arrived), arrived.path("signature").asString())).isFalse();
  }

  @Test
  void anEventThatTheShopRefusedIsSentAgainLater() {
    control("PUT", "/_stub/sink", Map.of("status", 500));
    String orderId = order(100).path("id").asString();
    control("PUT", "/_stub/orders/" + orderId + "/webhooks", Map.of("webhooks", "auto"));
    String paymentId = pay(orderId, Map.of("outcome", "failed")).path("payment").path("id").asString();
    JsonNode failed = events(paymentId).getFirst();

    // The first try at once, the second a second later.
    await().atMost(Duration.ofSeconds(10)).until(() -> sink(failed).size() >= 2);
    control("PUT", "/_stub/sink", Map.of("status", 200));
    await().atMost(Duration.ofSeconds(15))
        .until(() -> RazorpayStandIn.list(events(paymentId).getFirst().path("deliveries")).stream()
            .anyMatch(delivery -> delivery.path("status").asInt() == 200));

    var statuses = RazorpayStandIn.list(events(paymentId).getFirst().path("deliveries")).stream()
        .map(delivery -> delivery.path("status").asInt()).toList();
    assertThat(statuses.getLast()).isEqualTo(200);
    assertThat(statuses.subList(0, statuses.size() - 1)).isNotEmpty().containsOnly(500);
  }

  @Test
  void aShopThatTakesLongerThanFiveSecondsCountsAsNoAnswer() {
    control("PUT", "/_stub/sink", Map.of("status", 200, "delay_ms", 6000));
    JsonNode event = events(RazorpayStandInTest.capturedPayment(100)).get(1);

    JsonNode sent = control("POST", "/_stub/events/" + event.path("id").asString() + "/send", Map.of());
    assertThat(sent.path("deliveries").get(0).path("status").isNull()).isTrue();
    assertThat(sent.path("deliveries").get(0).path("error").asString()).isEqualTo("no answer within 5000 milliseconds");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          no times at all  | {"times":0}
          too many times   | {"times":51}
          a half signature | {"signature":"maybe"}
          """)
  void aSendingThatTheStandInCannotDoIsRefused(String what, String body) {
    JsonNode event = events(RazorpayStandInTest.capturedPayment(100)).get(1);

    var answer = send("POST", "/_stub/events/" + event.path("id").asString() + "/send", body, Map.of());
    assertThat(answer.status()).isEqualTo(400);
    assertThat(sink(event)).isEmpty();
  }

  // ---------------------------------------------------------------------------------------- the window

  @Test
  void theScriptAndTheWindowAreThere() {
    for (var page : Map.of("/v1/checkout.js", "application/javascript", "/_stub/checkout", "text/html").entrySet()) {
      var answer = raw(page.getKey());
      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(answer.headers().firstValue("Content-Type").orElseThrow()).startsWith(page.getValue());
    }
    assertThat(raw("/v1/checkout.js").body()).contains("window.Razorpay = Razorpay");
  }

  @Test
  void theWindowShowsTheOrderAsRazorpayKnowsItToItsOwnKeyOnly() {
    String orderId = order(129900).path("id").asString();

    var wrong = send("GET", "/_stub/checkout/order?key=rzp_test_AAAAAAAAAAAAAA&order_id=" + orderId, null, Map.of());
    assertThat(wrong.status()).isEqualTo(401);
    JsonNode shown = control("GET", "/_stub/checkout/order?key=" + KEY_ID + "&order_id=" + orderId, null);
    assertThat(shown.path("amount").asLong()).isEqualTo(129900);
    assertThat(shown.path("currency").asString()).isEqualTo("INR");
  }

  @Test
  void whatTheShopsPageSaysCannotChangeTheAmount() {
    String orderId = order(129900).path("id").asString();

    JsonNode paid =
        control("POST", "/_stub/checkout/pay", Map.of("key", KEY_ID, "order_id", orderId, "amount", 100, "method", "card"));
    assertThat(paid.path("payment").path("amount").asLong()).isEqualTo(129900);
    assertThat(paid.path("payment").path("method").asString()).isEqualTo("card");
    String signed = orderId + "|" + paid.path("checkout").path("razorpay_payment_id").asString();
    assertThat(RazorpayStandInTest.verifies(RazorpayStandIn.KEY_SECRET, signed, paid.path("checkout").path("razorpay_signature").asString()))
        .isTrue();
  }

  @Test
  void aPaymentLeftWaitingInTheWindowNamesItsPaymentOnly() {
    String orderId = order(100).path("id").asString();

    JsonNode waiting = control("POST", "/_stub/checkout/pay", Map.of("key", KEY_ID, "order_id", orderId, "outcome", "pending"));
    assertThat(waiting.propertyNames()).containsExactly("pending");
    assertThat(api("GET", "/v1/payments/" + waiting.path("pending").asString(), null).json().path("status").asString())
        .isEqualTo("created");
  }

  // ---------------------------------------------------------------------------------------- helpers

  private static List<JsonNode> sink(JsonNode event) {
    return RazorpayStandIn.list(control("GET", "/_stub/sink?event_id=" + event.path("id").asString(), null));
  }

  private static byte[] bytes(JsonNode arrived) {
    return arrived.path("body").asString().getBytes(StandardCharsets.UTF_8);
  }

  private static HttpResponse<String> raw(String path) {
    try {
      return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(address() + path)).build(), BodyHandlers.ofString());
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }
}
