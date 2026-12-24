package com.polluxkart.payment;

import static com.polluxkart.payment.RazorpayStandIn.KEY_SECRET;
import static com.polluxkart.payment.RazorpayStandIn.WEBHOOK_SECRET;
import static com.polluxkart.payment.RazorpayStandIn.api;
import static com.polluxkart.payment.RazorpayStandIn.control;
import static com.polluxkart.payment.RazorpayStandIn.events;
import static com.polluxkart.payment.RazorpayStandIn.order;
import static com.polluxkart.payment.RazorpayStandIn.pay;
import static com.polluxkart.payment.RazorpayStandIn.refunds;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stand-in for Razorpay answers as Razorpay's documentation says, so that a test of the shop proves
 * what it would prove against Razorpay. Every payment test of the shop rests on these.
 */
class RazorpayStandInTest {

  private static final JsonMapper JSON = new JsonMapper();

  // In the order of Razorpay's documented examples.
  static final List<String> ORDER =
      List.of(
          "id", "entity", "amount", "amount_paid", "amount_due", "currency", "receipt", "offer_id", "status",
          "attempts", "notes", "created_at");
  static final List<String> PAYMENT =
      List.of(
          "id", "entity", "amount", "currency", "status", "order_id", "invoice_id", "international", "method",
          "amount_refunded", "refund_status", "captured", "description", "card_id", "bank", "wallet", "vpa",
          "email", "contact", "notes", "fee", "tax", "error_code", "error_description", "error_source",
          "error_step", "error_reason", "acquirer_data", "created_at");
  static final List<String> REFUND =
      List.of(
          "id", "entity", "amount", "currency", "payment_id", "notes", "receipt", "acquirer_data", "created_at",
          "batch_id", "status", "speed_processed", "speed_requested");
  static final List<String> ERROR = List.of("code", "description", "source", "step", "reason", "metadata");

  // ---------------------------------------------------------------------------------------- signatures

  @Test
  void theTestsOwnCheckAgreesWithRazorpaysPublishedExamples() {
    // From the tests of Razorpay's own library for Node.js (razorpay-node, test/utils/razorpay-utils.spec.js).
    assertThat(Hmac.of("123456", "{\"a\":1,\"b\":2,\"c\":{\"d\":3}}"))
        .isEqualTo("2fe04e22977002e6c7cb553adab8b460cb9e2a4970d5953cb27a8472752e3bbc");
    assertThat(Hmac.of("EnLs21M47BllR3X8PSFtjtbd", "order_IEIaMR65cu6nz3|pay_IH4NVgf4Dreq1l"))
        .isEqualTo("0d4e745a1838664ad6c9c9902212a32d627d68e917290b0ad5f08ff4561bc50f");
    byte[] changed = "{\"a\":1,\"b\":2,\"c\":{\"d\":4}}".getBytes(StandardCharsets.UTF_8);
    assertThat(Hmac.verifies("123456", changed, "2fe04e22977002e6c7cb553adab8b460cb9e2a4970d5953cb27a8472752e3bbc"))
        .isFalse();
  }

  @Test
  void aShopperWhoPaidBringsBackAResultThatOnlyTheKeySecretCouldSign() {
    JsonNode order = order(129900);
    JsonNode paid = pay(order.path("id").asString(), Map.of("outcome", "captured", "method", "card"));
    JsonNode result = paid.path("checkout");

    assertThat(result.propertyNames())
        .containsExactly("razorpay_payment_id", "razorpay_order_id", "razorpay_signature");
    String orderId = result.path("razorpay_order_id").asString();
    String paymentId = result.path("razorpay_payment_id").asString();
    String signature = result.path("razorpay_signature").asString();
    assertThat(orderId).isEqualTo(order.path("id").asString());
    assertThat(paymentId).isEqualTo(paid.path("payment").path("id").asString());

    // The order's id as the shop knows it, a line, and the payment's id.
    assertThat(verifies(KEY_SECRET, orderId + "|" + paymentId, signature)).isTrue();
    assertThat(verifies("another-secret", orderId + "|" + paymentId, signature)).isFalse();
    assertThat(verifies(KEY_SECRET, order(129900).path("id").asString() + "|" + paymentId, signature)).isFalse();
    assertThat(verifies(KEY_SECRET, orderId + "|" + paymentId + "x", signature)).isFalse();
    assertThat(paid.path("error").isNull()).isTrue();
  }

  @Test
  void aForgedResultCanBeAskedFor() {
    JsonNode order = order(50000);
    JsonNode result =
        pay(order.path("id").asString(), Map.of("outcome", "captured", "signature", "wrong")).path("checkout");
    String signed = result.path("razorpay_order_id").asString() + "|" + result.path("razorpay_payment_id").asString();

    assertThat(verifies(KEY_SECRET, signed, result.path("razorpay_signature").asString())).isFalse();
  }

  // ---------------------------------------------------------------------------------------- orders

  @Test
  void anOrderLooksAsRazorpayDocumentsIt() {
    var answer = api("POST", "/v1/orders", Map.of("amount", 129900, "currency", "INR", "receipt", "attempt/7"));

    assertThat(answer.status()).isEqualTo(200);
    JsonNode order = answer.json();
    assertThat(order.propertyNames()).containsExactlyElementsOf(ORDER);
    assertThat(order.path("id").asString()).matches("order_[A-Za-z0-9]{14}");
    assertThat(order.path("entity").asString()).isEqualTo("order");
    assertThat(order.path("amount").asLong()).isEqualTo(129900);
    assertThat(order.path("amount_paid").asLong()).isZero();
    assertThat(order.path("amount_due").asLong()).isEqualTo(129900);
    assertThat(order.path("currency").asString()).isEqualTo("INR");
    assertThat(order.path("receipt").asString()).isEqualTo("attempt/7");
    assertThat(order.path("offer_id").isNull()).isTrue();
    assertThat(order.path("status").asString()).isEqualTo("created");
    assertThat(order.path("attempts").asInt()).isZero();
    // Razorpay writes notes without any as an empty list.
    assertThat(order.path("notes").isArray()).isTrue();
    assertThat(order.path("notes")).isEmpty();
    assertThat(order.path("created_at").asLong()).isGreaterThan(1_700_000_000L);
    // Written as PHP writes JSON, so a copy that a program wrote again is other bytes.
    assertThat(answer.text()).contains("\"receipt\":\"attempt\\/7\"");

    assertThat(api("GET", "/v1/orders/" + order.path("id").asString(), null).json()).isEqualTo(order);
  }

  /** The shop's tests count the Razorpay orders of one attempt by its receipt, as Razorpay's list filters them. */
  @Test
  void ordersAreListedByTheirReceipt() {
    String receipt = UUID.randomUUID().toString();
    String first =
        api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR", "receipt", receipt))
            .json()
            .required("id")
            .asString();
    String second =
        api("POST", "/v1/orders", Map.of("amount", 200, "currency", "INR", "receipt", receipt))
            .json()
            .required("id")
            .asString();
    api("POST", "/v1/orders", Map.of("amount", 300, "currency", "INR", "receipt", "another"));

    JsonNode listed = api("GET", "/v1/orders?receipt=" + receipt, null).json();

    assertThat(listed.required("entity").asString()).isEqualTo("collection");
    assertThat(listed.required("count").asInt()).isEqualTo(2);
    assertThat(listed.required("items").get(0).required("id").asString()).isEqualTo(second);
    assertThat(listed.required("items").get(1).required("id").asString()).isEqualTo(first);
    assertThat(api("GET", "/v1/orders", null).status()).isEqualTo(400);
  }

  @Test
  void notesComeBackAsTheyWereSent() {
    JsonNode order =
        api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR", "notes", Map.of("attempt", "7")))
            .json();

    assertThat(order.path("notes")).isEqualTo(JSON.readTree("{\"attempt\":\"7\"}"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          less than one rupee      | {"amount":99,"currency":"INR"}                         | amount   | The amount must be atleast INR 1.00
          not a whole number       | {"amount":100.5,"currency":"INR"}                      | amount   | The amount must be an integer.
          a text                   | {"amount":"100","currency":"INR"}                      | amount   | The amount must be an integer.
          no amount                | {"currency":"INR"}                                     | amount   | The amount field is required.
          no currency              | {"amount":100}                                         | currency | The currency field is required.
          another currency         | {"amount":100,"currency":"USD"}                        | currency | Currency is not supported
          a receipt that is long   | {"amount":100,"currency":"INR","receipt":"%s"}         | receipt  | The receipt may not be greater than 40 characters.
          a field Razorpay lacks   | {"amount":100,"currency":"INR","discount":5}           | discount | discount is/are not required and should not be sent
          sixteen notes            | {"amount":100,"currency":"INR","notes":%s}             | notes    | notes can have at most 15 texts of at most 256 characters
          a note that is no text   | {"amount":100,"currency":"INR","notes":{"a":1}}        | notes    | notes can have at most 15 texts of at most 256 characters
          """)
  void anOrderThatRazorpayRefusesIsRefusedInItsWords(String what, String body, String field, String error) {
    String sixteen = JSON.writeValueAsString(numbered(16));
    var answer = api("POST", "/v1/orders", body.formatted(body.contains("receipt") ? "r".repeat(41) : sixteen));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.json().path("error").propertyNames()).containsExactlyElementsOf(withField());
    assertThat(answer.json().path("error").path("code").asString()).isEqualTo("BAD_REQUEST_ERROR");
    assertThat(answer.json().path("error").path("source").asString()).isEqualTo("business");
    assertThat(answer.json().path("error").path("reason").asString()).isEqualTo("input_validation_failed");
    assertThat(answer.json().path("error").path("field").asString()).isEqualTo(field);
    assertThat(answer.error()).isEqualTo(error);
  }

  @Test
  void theSmallestOrderAndTheLongestReceiptAreTaken() {
    var notes = numbered(15);
    notes.put("long", "n".repeat(256));
    notes.remove("15");
    var answer =
        api("POST", "/v1/orders", Map.of("amount", 100, "currency", "INR", "receipt", "r".repeat(40), "notes", notes));

    assertThat(answer.status()).as(answer.text()).isEqualTo(200);
  }

  @Test
  void aBodyThatIsNoJsonObjectIsRefused() {
    var refused =
        Map.of(
            "amount=100", "The request body is not JSON",
            "[1]", "The request body is not a JSON object",
            "null", "The request body is not a JSON object");
    for (var body : refused.entrySet()) {
      var answer = api("POST", "/v1/orders", body.getKey());
      assertThat(answer.status()).as(body.getKey()).isEqualTo(400);
      assertThat(answer.json().path("error").path("code").asString()).isEqualTo("BAD_REQUEST_ERROR");
      assertThat(answer.error()).as(body.getKey()).isEqualTo(body.getValue());
    }
  }

  @Test
  void whatDoesNotExistIsRefusedAsRazorpayRefusesIt() {
    for (String path :
        List.of("/v1/orders/order_AAAAAAAAAAAAAA", "/v1/payments/pay_AAAAAAAAAAAAAA", "/v1/refunds/rfnd_AAAAAAAAAAAAAA",
            "/v1/orders/order_AAAAAAAAAAAAAA/payments", "/v1/payments/pay_AAAAAAAAAAAAAA/refunds")) {
      var answer = api("GET", path, null);
      assertThat(answer.status()).as(path).isEqualTo(400);
      assertThat(answer.error()).isEqualTo("The id provided does not exist");
    }
    var nowhere = api("GET", "/v1/nowhere", null);
    assertThat(nowhere.status()).isEqualTo(404);
    assertThat(nowhere.json().path("error").path("code").asString()).isEqualTo("BAD_REQUEST_ERROR");
  }

  // ---------------------------------------------------------------------------------------- payments

  @Test
  void aCapturedPaymentAndItsOrderLookAsRazorpayDocumentsThem() {
    String orderId = order(129900).path("id").asString();
    String paymentId = pay(orderId, Map.of("outcome", "captured", "method", "card")).path("payment").path("id").asString();

    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.propertyNames()).containsExactlyElementsOf(PAYMENT);
    assertThat(paymentId).matches("pay_[A-Za-z0-9]{14}");
    assertThat(payment.path("entity").asString()).isEqualTo("payment");
    assertThat(payment.path("amount").asLong()).isEqualTo(129900);
    assertThat(payment.path("currency").asString()).isEqualTo("INR");
    assertThat(payment.path("status").asString()).isEqualTo("captured");
    assertThat(payment.path("captured").asBoolean()).isTrue();
    assertThat(payment.path("order_id").asString()).isEqualTo(orderId);
    assertThat(payment.path("method").asString()).isEqualTo("card");
    assertThat(payment.path("amount_refunded").asLong()).isZero();
    assertThat(payment.path("refund_status").isNull()).isTrue();
    assertThat(payment.path("fee").asLong()).isPositive();
    assertThat(payment.path("tax").asLong()).isPositive();
    assertThat(payment.path("error_code").isNull()).isTrue();

    JsonNode order = api("GET", "/v1/orders/" + orderId, null).json();
    assertThat(order.path("status").asString()).isEqualTo("paid");
    assertThat(order.path("amount_paid").asLong()).isEqualTo(129900);
    assertThat(order.path("amount_due").asLong()).isZero();
    assertThat(order.path("attempts").asInt()).isEqualTo(1);

    JsonNode all = api("GET", "/v1/orders/" + orderId + "/payments", null).json();
    assertThat(all.propertyNames()).containsExactly("entity", "count", "items");
    assertThat(all.path("entity").asString()).isEqualTo("collection");
    assertThat(all.path("count").asInt()).isEqualTo(1);
    assertThat(all.path("items").get(0)).isEqualTo(payment);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"upi, vpa", "card, card_id", "netbanking, bank", "wallet, wallet"})
  void eachWayToPayFillsInItsOwnField(String method, String field) {
    JsonNode payment = pay(order(100).path("id").asString(), Map.of("method", method)).path("payment");

    assertThat(payment.path("method").asString()).isEqualTo(method);
    for (String each : List.of("vpa", "card_id", "bank", "wallet")) {
      assertThat(payment.path(each).isNull()).as(each).isEqualTo(!each.equals(field));
    }
  }

  @Test
  void aPaymentThatIsOnlyAuthorizedIsCapturedOnceAndForItsOwnAmount() {
    String orderId = order(50000).path("id").asString();
    JsonNode paid = pay(orderId, Map.of("outcome", "authorized"));
    String paymentId = paid.path("payment").path("id").asString();

    assertThat(paid.path("payment").path("status").asString()).isEqualTo("authorized");
    assertThat(paid.path("payment").path("captured").asBoolean()).isFalse();
    // Razorpay gives the page its result as soon as the bank says yes.
    assertThat(paid.path("checkout").path("razorpay_payment_id").asString()).isEqualTo(paymentId);
    assertThat(api("GET", "/v1/orders/" + orderId, null).json().path("status").asString()).isEqualTo("attempted");

    String capture = "/v1/payments/" + paymentId + "/capture";
    assertThat(api("POST", capture, Map.of("amount", 49900, "currency", "INR")).error())
        .isEqualTo("Capture amount must be equal to the amount authorized");
    assertThat(api("POST", capture, Map.of("amount", 50000)).error()).isEqualTo("The currency field is required.");
    var captured = api("POST", capture, Map.of("amount", 50000, "currency", "INR"));
    assertThat(captured.status()).isEqualTo(200);
    assertThat(captured.json().path("status").asString()).isEqualTo("captured");
    assertThat(api("GET", "/v1/orders/" + orderId, null).json().path("status").asString()).isEqualTo("paid");

    var again = api("POST", capture, Map.of("amount", 50000, "currency", "INR"));
    assertThat(again.status()).isEqualTo(400);
    assertThat(again.error()).isEqualTo("This payment has already been captured");
    assertThat(eventNames(paymentId)).containsExactly("payment.authorized", "payment.captured", "order.paid");
  }

  @Test
  void onlyAnAuthorizedPaymentCanBeCaptured() {
    String paymentId = pay(order(100).path("id").asString(), Map.of("outcome", "failed")).path("payment").path("id").asString();

    var answer = api("POST", "/v1/payments/" + paymentId + "/capture", Map.of("amount", 100, "currency", "INR"));
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.error()).isEqualTo("Only payments which have been authorized and not yet captured can be captured");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "declined, bank, payment_authorization, payment_failed",
    "insufficient_funds, customer, payment_authorization, insufficient_funds",
    "cancelled, customer, payment_authentication, payment_cancelled",
    "timed_out, customer, payment_authentication, payment_timed_out"
  })
  void aFailedPaymentSaysWhyInThePaymentAndToThePage(String reason, String source, String step, String why) {
    String orderId = order(299900).path("id").asString();
    JsonNode paid = pay(orderId, Map.of("outcome", "failed", "reason", reason));
    JsonNode payment = paid.path("payment");
    String paymentId = payment.path("id").asString();

    assertThat(payment.path("status").asString()).isEqualTo("failed");
    assertThat(payment.path("captured").asBoolean()).isFalse();
    assertThat(payment.path("error_code").asString()).isEqualTo("BAD_REQUEST_ERROR");
    assertThat(payment.path("error_source").asString()).isEqualTo(source);
    assertThat(payment.path("error_step").asString()).isEqualTo(step);
    assertThat(payment.path("error_reason").asString()).isEqualTo(why);
    assertThat(payment.path("error_description").asString()).isNotBlank();
    assertThat(paid.path("checkout").isNull()).isTrue();

    // What Checkout gives the page's listener for payment.failed.
    JsonNode error = paid.path("error").path("error");
    assertThat(error.propertyNames()).containsExactlyElementsOf(ERROR);
    assertThat(error.path("reason").asString()).isEqualTo(why);
    assertThat(error.path("metadata").path("order_id").asString()).isEqualTo(orderId);
    assertThat(error.path("metadata").path("payment_id").asString()).isEqualTo(paymentId);
    assertThat(eventNames(paymentId)).containsExactly("payment.failed");
  }

  @Test
  void aShopperWhoWasDeclinedTriesAgainOnTheSameOrder() {
    String orderId = order(299900).path("id").asString();
    pay(orderId, Map.of("outcome", "failed"));
    pay(orderId, Map.of("outcome", "captured"));

    JsonNode order = api("GET", "/v1/orders/" + orderId, null).json();
    assertThat(order.path("attempts").asInt()).isEqualTo(2);
    assertThat(order.path("status").asString()).isEqualTo("paid");
    assertThat(list(api("GET", "/v1/orders/" + orderId + "/payments", null).json().path("items")))
        .extracting(payment -> payment.path("status").asString())
        .containsExactly("failed", "captured");
  }

  @Test
  void aPaidOrderTakesNoSecondPayment() {
    String orderId = order(100).path("id").asString();
    pay(orderId, Map.of());

    var again = RazorpayStandIn.send("POST", "/_stub/orders/" + orderId + "/payments", Map.of(), Map.of());
    assertThat(again.status()).isEqualTo(400);
    assertThat(again.error()).isEqualTo("This order has already been paid");
  }

  @Test
  void aUpiPaymentWaitsForTheShopperAndIsSettledLater() {
    String orderId = order(149900).path("id").asString();
    JsonNode paid = pay(orderId, Map.of("outcome", "pending", "method", "upi"));
    String paymentId = paid.path("payment").path("id").asString();

    assertThat(paid.path("payment").path("status").asString()).isEqualTo("created");
    assertThat(paid.path("checkout").isNull()).isTrue();
    assertThat(paid.path("error").isNull()).isTrue();
    assertThat(events(paymentId)).isEmpty();

    JsonNode settled = control("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "captured"));
    assertThat(settled.path("status").asString()).isEqualTo("captured");
    assertThat(eventNames(paymentId)).containsExactly("payment.authorized", "payment.captured", "order.paid");
    assertThat(api("GET", "/v1/orders/" + orderId, null).json().path("status").asString()).isEqualTo("paid");

    var backwards =
        RazorpayStandIn.send("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "failed"), Map.of());
    assertThat(backwards.status()).isEqualTo(400);
    assertThat(backwards.error()).isEqualTo("The stand-in cannot move a captured payment to failed");
  }

  @Test
  void aPaymentThatRanOutCanStillBeCapturedLate() {
    String orderId = order(149900).path("id").asString();
    String paymentId = pay(orderId, Map.of("outcome", "pending")).path("payment").path("id").asString();

    control("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "failed"));
    assertThat(api("GET", "/v1/payments/" + paymentId, null).json().path("error_reason").asString())
        .isEqualTo("payment_timed_out");
    control("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "captured"));

    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.path("status").asString()).isEqualTo("captured");
    assertThat(payment.path("error_code").isNull()).isTrue();
    assertThat(eventNames(paymentId))
        .containsExactly("payment.failed", "payment.authorized", "payment.captured", "order.paid");
  }

  @Test
  void aDeclinedPaymentCanStillBeAuthorizedLateAndIsAuthorizedOnce() {
    String orderId = order(149900).path("id").asString();
    String paymentId = pay(orderId, Map.of("outcome", "failed")).path("payment").path("id").asString();
    String settle = "/_stub/payments/" + paymentId + "/settle";

    assertThat(control("POST", settle, Map.of("outcome", "authorized")).path("status").asString()).isEqualTo("authorized");
    assertThat(control("POST", settle, Map.of("outcome", "captured")).path("status").asString()).isEqualTo("captured");
    // Authorized once, however the payment got there.
    assertThat(eventNames(paymentId))
        .containsExactly("payment.failed", "payment.authorized", "payment.captured", "order.paid");
  }

  /** C1 of #143: Razorpay gives back an authorized payment that nobody captured in time, all of it. */
  @Test
  void anAuthorizedPaymentThatNobodyCapturedIsGivenBack() {
    String orderId = order(149900).path("id").asString();
    String paymentId = pay(orderId, Map.of("outcome", "authorized")).path("payment").path("id").asString();

    JsonNode given = control("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "refunded"));

    assertThat(given.path("status").asString()).isEqualTo("refunded");
    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.path("status").asString()).isEqualTo("refunded");
    assertThat(payment.path("captured").asBoolean()).isFalse();
    assertThat(payment.path("amount_refunded").asLong()).isEqualTo(149900);
    assertThat(payment.path("refund_status").asString()).isEqualTo("full");
    assertThat(refunds(paymentId))
        .singleElement()
        .satisfies(
            refund -> {
              assertThat(refund.path("amount").asLong()).isEqualTo(149900);
              assertThat(refund.path("status").asString()).isEqualTo("processed");
            });
    assertThat(eventNames(paymentId)).containsExactly("payment.authorized", "refund.created", "refund.processed");
    assertThat(api("GET", "/v1/orders/" + orderId, null).json().path("status").asString())
        .as("never paid")
        .isEqualTo("attempted");
  }

  /** C2 of #143: only an authorized payment is given back so. */
  @ParameterizedTest
  @ValueSource(strings = {"pending", "failed", "captured"})
  void onlyAnAuthorizedPaymentIsGivenBackByItself(String outcome) {
    String paymentId =
        pay(order(149900).path("id").asString(), Map.of("outcome", outcome)).path("payment").path("id").asString();

    var answer =
        RazorpayStandIn.send(
            "POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", "refunded"), Map.of());

    assertThat(answer.status()).isEqualTo(400);
    assertThat(refunds(paymentId)).isEmpty();
  }

  @Test
  void aPaymentForAnotherAmountOrCurrencyIsSignedAllTheSame() {
    String orderId = order(299900).path("id").asString();
    JsonNode paid = pay(orderId, Map.of("amount", 100, "currency", "USD"));
    JsonNode result = paid.path("checkout");

    // The signature covers the ids only, so only fetching the payment shows that it is not the order's.
    assertThat(verifies(KEY_SECRET, orderId + "|" + result.path("razorpay_payment_id").asString(),
            result.path("razorpay_signature").asString()))
        .isTrue();
    JsonNode payment = api("GET", "/v1/payments/" + result.path("razorpay_payment_id").asString(), null).json();
    assertThat(payment.path("amount").asLong()).isEqualTo(100);
    assertThat(payment.path("currency").asString()).isEqualTo("USD");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          an outcome it does not know | {"outcome":"stolen"}   | outcome is one of captured, authorized, failed, pending
          a way to pay it lacks       | {"method":"cash"}      | method is one of upi, card, netbanking, wallet
          a reason it lacks           | {"reason":"tired"}     | reason is one of declined, insufficient_funds, cancelled, timed_out
          no amount                   | {"amount":0}           | amount is a whole number of paise
          """)
  void whatTheStandInCannotDoIsRefused(String what, String body, String error) {
    var answer = RazorpayStandIn.send("POST", "/_stub/orders/" + order(100).path("id").asString() + "/payments", body, Map.of());

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.error()).isEqualTo(error);
  }

  // ---------------------------------------------------------------------------------------- webhooks

  @Test
  void everyChangeIsAnEventSignedOverItsExactBytes() {
    String orderId = order(129900).path("id").asString();
    String paymentId =
        pay(orderId, Map.of("description", "Order 2026/7 for ₹1,299")).path("payment").path("id").asString();
    List<JsonNode> events = events(paymentId);

    assertThat(events).extracting(event -> event.path("event").asString())
        .containsExactly("payment.authorized", "payment.captured", "order.paid");
    assertThat(events).extracting(event -> event.path("id").asString())
        .allMatch(id -> id.matches("evt_[A-Za-z0-9]{14}"))
        .doesNotHaveDuplicates();
    // Razorpay's servers write "/" and every character outside ASCII escaped.
    assertThat(events.getFirst().path("body").asString()).contains("Order 2026\\/7 for \\u20b91,299");
    for (JsonNode event : events) {
      byte[] body = event.path("body").asString().getBytes(StandardCharsets.UTF_8);
      String signature = event.path("signature").asString();
      assertThat(Hmac.verifies(WEBHOOK_SECRET, body, signature)).isTrue();
      assertThat(Hmac.verifies(KEY_SECRET, body, signature)).as("the key secret is not the webhook secret").isFalse();
      for (int at : new int[] {0, body.length / 2, body.length - 1}) {
        byte[] changed = body.clone();
        changed[at] ^= 1;
        assertThat(Hmac.verifies(WEBHOOK_SECRET, changed, signature)).as("byte %d changed", at).isFalse();
      }
      // Read and written again, the same JSON is other bytes, so only the bytes received can be checked.
      byte[] again = JSON.writeValueAsBytes(JSON.readTree(body));
      assertThat(again).isNotEqualTo(body);
      assertThat(Hmac.verifies(WEBHOOK_SECRET, again, signature)).isFalse();
    }
  }

  @Test
  void anEventIsWhatRazorpaySendsAndKeepsThePaymentAsItWasThen() {
    String orderId = order(129900).path("id").asString();
    String paymentId = pay(orderId, Map.of()).path("payment").path("id").asString();
    List<JsonNode> bodies = events(paymentId).stream().map(event -> JSON.readTree(event.path("body").asString())).toList();

    for (JsonNode body : bodies) {
      assertThat(body.propertyNames()).containsExactly("entity", "account_id", "event", "contains", "payload", "created_at");
      assertThat(body.path("entity").asString()).isEqualTo("event");
      assertThat(body.path("account_id").asString()).matches("acc_[A-Za-z0-9]{14}");
      assertThat(body.path("payload").path("payment").path("entity").propertyNames()).containsExactlyElementsOf(PAYMENT);
    }
    JsonNode authorized = bodies.get(0);
    assertThat(authorized.path("contains")).isEqualTo(JSON.readTree("[\"payment\"]"));
    // Sent later or again, it still says what was true when it happened.
    assertThat(authorized.path("payload").path("payment").path("entity").path("status").asString()).isEqualTo("authorized");
    assertThat(bodies.get(1).path("payload").path("payment").path("entity").path("status").asString()).isEqualTo("captured");
    JsonNode paid = bodies.get(2);
    assertThat(paid.path("contains")).isEqualTo(JSON.readTree("[\"payment\",\"order\"]"));
    assertThat(paid.path("payload").path("order").path("entity").propertyNames()).containsExactlyElementsOf(ORDER);
    assertThat(paid.path("payload").path("order").path("entity").path("status").asString()).isEqualTo("paid");
  }

  // ---------------------------------------------------------------------------------------- refunds

  @Test
  void aWholeRefundLooksAsRazorpayDocumentsItAndIsRecorded() {
    String paymentId = capturedPayment(50000);
    var answer = api("POST", "/v1/payments/" + paymentId + "/refund", Map.of());

    assertThat(answer.status()).isEqualTo(200);
    JsonNode refund = answer.json();
    assertThat(refund.propertyNames()).containsExactlyElementsOf(REFUND);
    assertThat(refund.path("id").asString()).matches("rfnd_[A-Za-z0-9]{14}");
    assertThat(refund.path("entity").asString()).isEqualTo("refund");
    assertThat(refund.path("amount").asLong()).isEqualTo(50000);
    assertThat(refund.path("payment_id").asString()).isEqualTo(paymentId);
    assertThat(refund.path("status").asString()).isEqualTo("processed");
    assertThat(refund.path("speed_requested").asString()).isEqualTo("normal");

    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.path("status").asString()).isEqualTo("refunded");
    assertThat(payment.path("amount_refunded").asLong()).isEqualTo(50000);
    assertThat(payment.path("refund_status").asString()).isEqualTo("full");

    String id = refund.path("id").asString();
    assertThat(api("GET", "/v1/refunds/" + id, null).json()).isEqualTo(refund);
    assertThat(api("GET", "/v1/payments/" + paymentId + "/refunds/" + id, null).json()).isEqualTo(refund);
    assertThat(api("GET", "/v1/payments/" + paymentId + "/refunds", null).json().path("items").get(0)).isEqualTo(refund);
    assertThat(refunds(paymentId)).singleElement().satisfies(recorded -> {
      assertThat(recorded.path("id").asString()).isEqualTo(id);
      assertThat(recorded.path("idempotency_key").isNull()).isTrue();
    });
    assertThat(eventNames(paymentId)).endsWith("refund.created", "refund.processed");
    JsonNode body = JSON.readTree(events(paymentId).getLast().path("body").asString());
    assertThat(body.path("contains")).isEqualTo(JSON.readTree("[\"refund\",\"payment\"]"));
    assertThat(body.path("payload").path("refund").path("entity").propertyNames()).containsExactlyElementsOf(REFUND);
  }

  @Test
  void partsOfAPaymentAreRefundedUntilNothingIsLeft() {
    String paymentId = capturedPayment(50000);
    String refund = "/v1/payments/" + paymentId + "/refund";

    assertThat(api("POST", refund, Map.of("amount", 20000)).status()).isEqualTo(200);
    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.path("status").asString()).isEqualTo("captured");
    assertThat(payment.path("refund_status").asString()).isEqualTo("partial");

    var tooMuch = api("POST", refund, Map.of("amount", 30001));
    assertThat(tooMuch.status()).isEqualTo(400);
    assertThat(tooMuch.error()).isEqualTo("The total refund amount is greater than the refund payment amount");
    assertThat(api("POST", refund, Map.of("amount", 30000, "speed", "optimum")).json().path("speed_processed").asString())
        .isEqualTo("instant");
    assertThat(api("POST", refund, Map.of("amount", 100)).error()).isEqualTo("The payment has been fully refunded already");
    assertThat(refunds(paymentId)).extracting(each -> each.path("amount").asLong()).containsExactly(20000L, 30000L);
  }

  @Test
  void aRefundThatRazorpayRefusesIsRefused() {
    String paymentId = capturedPayment(50000);
    String refund = "/v1/payments/" + paymentId + "/refund";

    assertThat(api("POST", refund, Map.of("amount", 99)).error()).isEqualTo("The refund amount must be at least INR 1.00");
    assertThat(api("POST", refund, Map.of("speed", "slow")).error()).isEqualTo("The selected speed is invalid.");
    assertThat(api("POST", refund, Map.of("reason", "x")).error()).isEqualTo("reason is/are not required and should not be sent");
    String authorized = pay(order(100).path("id").asString(), Map.of("outcome", "authorized")).path("payment").path("id").asString();
    assertThat(api("POST", "/v1/payments/" + authorized + "/refund", Map.of()).error())
        .isEqualTo("Only a captured payment can be refunded");
    assertThat(refunds(paymentId)).isEmpty();
    assertThat(refunds(authorized)).isEmpty();
  }

  @Test
  void aSecondRefundWithAReceiptOfThePaymentIsRefusedUnlessItsKeyServesIt() {
    String paymentId = capturedPayment(50000);
    String refund = "/v1/payments/" + paymentId + "/refund";
    Map<String, Object> asked = Map.of("amount", 10000, "receipt", "receipt-of-the-shop");
    Map<String, String> key = Map.of("X-Refund-Idempotency", "key-of-the-first-refund");

    String first = api("POST", refund, asked, key).json().path("id").asString();
    assertThat(api("POST", refund, asked, key).json().path("id").asString()).isEqualTo(first);
    var again = api("POST", refund, asked, Map.of("X-Refund-Idempotency", "another-key-entirely"));
    assertThat(again.status()).isEqualTo(400);
    assertThat(again.json().path("error").path("field").asString()).isEqualTo("receipt");
    assertThat(api("POST", refund, asked).status()).isEqualTo(400);
    // Another payment may have the same receipt.
    assertThat(api("POST", "/v1/payments/" + capturedPayment(50000) + "/refund", asked).status()).isEqualTo(200);
    assertThat(refunds(paymentId)).singleElement().satisfies(made -> assertThat(made.path("id").asString()).isEqualTo(first));
  }

  @Test
  void tenRefundsWithOneIdempotencyKeyAtTheSameMomentMakeOneRefund() throws Exception {
    String paymentId = capturedPayment(50000);
    String key = "refund-" + paymentId;
    var barrier = new CyclicBarrier(10);
    var calls = new ArrayList<Callable<RazorpayStandIn.Answer>>();
    for (int i = 0; i < 10; i++) {
      calls.add(() -> {
        barrier.await();
        return api("POST", "/v1/payments/" + paymentId + "/refund", Map.of("amount", 10000), Map.of("X-Refund-Idempotency", key));
      });
    }
    try (var threads = Executors.newFixedThreadPool(10)) {
      var ids = new ArrayList<String>();
      for (var answer : threads.invokeAll(calls)) {
        assertThat(answer.get().status()).isEqualTo(200);
        ids.add(answer.get().json().path("id").asString());
      }
      assertThat(ids).containsOnly(ids.getFirst());
    }
    assertThat(refunds(paymentId)).singleElement()
        .satisfies(refund -> assertThat(refund.path("idempotency_key").asString()).isEqualTo(key));
    assertThat(api("GET", "/v1/payments/" + paymentId, null).json().path("amount_refunded").asLong()).isEqualTo(10000);

    var other = api("POST", "/v1/payments/" + paymentId + "/refund", Map.of("amount", 20000), Map.of("X-Refund-Idempotency", key));
    assertThat(other.status()).isEqualTo(409);
    assertThat(refunds(paymentId)).hasSize(1);
  }

  @Test
  void anIdempotencyKeyThatRazorpayRefusesIsRefused() {
    String paymentId = capturedPayment(50000);
    for (String key : List.of("short-key", "has a space", "has/slash-1")) {
      var answer = api("POST", "/v1/payments/" + paymentId + "/refund", Map.of(), Map.of("X-Refund-Idempotency", key));
      assertThat(answer.status()).as(key).isEqualTo(400);
    }
    assertThat(refunds(paymentId)).isEmpty();
  }

  @Test
  void aRefundCanWaitAndThenBeProcessedOrFail() {
    String paymentId = capturedPayment(50000);
    control("PUT", "/_stub/payments/" + paymentId + "/refunds-begin", Map.of("status", "pending"));

    JsonNode first = api("POST", "/v1/payments/" + paymentId + "/refund", Map.of("amount", 20000)).json();
    JsonNode second = api("POST", "/v1/payments/" + paymentId + "/refund", Map.of("amount", 30000)).json();
    assertThat(first.path("status").asString()).isEqualTo("pending");
    assertThat(api("GET", "/v1/payments/" + paymentId, null).json().path("status").asString()).isEqualTo("refunded");

    String settle = "/_stub/refunds/%s/settle";
    assertThat(control("POST", settle.formatted(first.path("id").asString()), Map.of("status", "processed")).path("status").asString())
        .isEqualTo("processed");
    control("POST", settle.formatted(second.path("id").asString()), Map.of("status", "failed"));

    JsonNode payment = api("GET", "/v1/payments/" + paymentId, null).json();
    assertThat(payment.path("status").asString()).isEqualTo("captured");
    assertThat(payment.path("amount_refunded").asLong()).isEqualTo(20000);
    assertThat(api("GET", "/v1/refunds/" + second.path("id").asString(), null).json().path("status").asString())
        .isEqualTo("failed");
    assertThat(eventNames(paymentId).subList(3, 7))
        .containsExactly("refund.created", "refund.created", "refund.processed", "refund.failed");
    var twice = RazorpayStandIn.send("POST", settle.formatted(first.path("id").asString()), Map.of("status", "failed"), Map.of());
    assertThat(twice.status()).isEqualTo(400);
    assertThat(twice.error()).isEqualTo("The refund is processed already");
  }

  // ---------------------------------------------------------------------------------------- helpers

  static String capturedPayment(long amount) {
    return pay(order(amount).path("id").asString(), Map.of("outcome", "captured")).path("payment").path("id").asString();
  }

  static List<String> eventNames(String paymentId) {
    return events(paymentId).stream().map(event -> event.path("event").asString()).toList();
  }

  static boolean verifies(String secret, String message, String signature) {
    return Hmac.verifies(secret, message.getBytes(StandardCharsets.UTF_8), signature);
  }

  static List<JsonNode> list(JsonNode array) {
    return RazorpayStandIn.list(array);
  }

  private static Map<String, String> numbered(int howMany) {
    var notes = new HashMap<String, String>();
    for (int i = 1; i <= howMany; i++) {
      notes.put(String.valueOf(i), "note");
    }
    return notes;
  }

  private static List<String> withField() {
    var fields = new ArrayList<>(ERROR);
    fields.add("field");
    return fields;
  }
}
