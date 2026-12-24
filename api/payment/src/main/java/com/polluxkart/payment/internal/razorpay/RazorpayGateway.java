package com.polluxkart.payment.internal.razorpay;

import com.polluxkart.payment.internal.GatewayFailure;
import com.polluxkart.payment.internal.GatewayFailure.Kind;
import com.polluxkart.payment.internal.PaymentGateway;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.Secret;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to Razorpay's API, or to a stand-in at another address that answers in Razorpay's words. The only class
 * that knows Razorpay's paths, field names and statuses.
 *
 * <p>Every request has both time limits. One that changes something is never sent twice by itself, unless Razorpay
 * gives back the same answer to it, as to a refund with its idempotency key; one that only reads is, a few times. The key secret goes into the header of each request, into the check of a signature, and nowhere
 * else; the webhook secret only into the check of Razorpay's messages. A failure is logged with its kind and status, and with Razorpay's {@code code},
 * {@code reason} and {@code field} when it says them; never with Razorpay's {@code description}, which may change its
 * words, nor with what was sent.
 */
@Component
public class RazorpayGateway implements PaymentGateway {

  private static final Logger LOG = LoggerFactory.getLogger(RazorpayGateway.class);

  private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

  /** As Razorpay writes the id of an order. */
  static final Pattern ORDER_ID = Pattern.compile("order_[A-Za-z0-9]{14}");

  /** As Razorpay writes the id of a payment. */
  static final Pattern PAYMENT_ID = Pattern.compile("pay_[A-Za-z0-9]{14}");

  /** As Razorpay writes the id of a refund. */
  static final Pattern REFUND_ID = Pattern.compile("rfnd_[A-Za-z0-9]{14}");

  /** The most refunds that Razorpay lists of one payment at once. */
  private static final int MOST_REFUNDS = 100;

  /** How often Razorpay is asked for what it knows, at most, before the shop counts it as no answer. */
  private static final int MOST_TRIES = 3;

  /** The wait before the second try, in milliseconds. The one before the third is twice as long. */
  private static final long FIRST_PAUSE = 200;

  private static final String NO_ORDER = "Razorpay did not create its order";
  private static final String NO_PAYMENT = "Razorpay did not say what became of a payment";
  private static final String NO_PAYMENTS = "Razorpay did not say which payments an order has";
  private static final String NO_REFUND = "Razorpay did not say that it made a refund";
  private static final String NO_REFUNDS = "Razorpay did not say which refunds a payment has";
  private static final String NO_REFUND_STATE = "Razorpay did not say what became of a refund";

  private static final JsonMapper JSON = new JsonMapper();

  private final String keyId;
  private final Secret keySecret;
  private final Secret webhookSecret;
  private final Duration answerWithin;
  private final RestClient razorpay;

  RazorpayGateway(RazorpaySettings settings) {
    this.keyId = settings.keyId();
    this.keySecret = settings.keySecret();
    this.webhookSecret = settings.webhookSecret();
    this.answerWithin = settings.answerWithin();
    var requests =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder()
                .connectTimeout(settings.connectWithin())
                // Never to another address than the one in the settings, where the key goes.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    requests.setReadTimeout(settings.answerWithin());
    this.razorpay =
        RestClient.builder()
            .baseUrl(settings.address())
            .requestFactory(requests)
            .defaultHeaders(headers -> headers.setBasicAuth(settings.keyId(), settings.keySecret().reveal()))
            .build();
  }

  @Override
  public String keyId() {
    return keyId;
  }

  @Override
  public ProviderOrder createOrder(Money amount, UUID receipt, String orderNumber) {
    refuseInsideATransaction();
    var asked = new LinkedHashMap<String, Object>();
    asked.put("amount", amount.paise());
    asked.put("currency", "INR");
    asked.put("receipt", receipt.toString());
    asked.put("notes", Map.of("order_number", orderNumber));
    JsonNode order =
        read(
            NO_ORDER,
            razorpay
                .post()
                .uri("/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(JSON.writeValueAsString(asked)));
    String id = order.path("id").asString("");
    long paise = order.path("amount").asLong(-1);
    if (!ORDER_ID.matcher(id).matches()
        || paise != amount.paise()
        || !"INR".equals(order.path("currency").asString(""))
        || !"created".equals(order.path("status").asString(""))
        || !receipt.toString().equals(order.path("receipt").asString(""))) {
      throw unexpected(NO_ORDER, order);
    }
    return new ProviderOrder(id, new Money(paise));
  }

  @Override
  public boolean genuine(String razorpayOrderId, String razorpayPaymentId, String signature) {
    byte[] signed = (razorpayOrderId + "|" + razorpayPaymentId).getBytes(StandardCharsets.UTF_8);
    return RazorpaySignature.fits(keySecret, signed, signature);
  }

  @Override
  public boolean signedByRazorpay(byte[] body, String signature) {
    return RazorpaySignature.fits(webhookSecret, body, signature);
  }

  @Override
  public ProviderEvent readEvent(byte[] body, @Nullable String eventId) {
    return RazorpayEvents.read(body, eventId);
  }

  @Override
  public ProviderPayment fetchPayment(String razorpayPaymentId) {
    refuseInsideATransaction();
    if (!PAYMENT_ID.matcher(razorpayPaymentId).matches()) {
      throw new IllegalArgumentException("not the id of a payment of Razorpay's");
    }
    return readAgainWhenLost(
        () -> {
          JsonNode payment = read(NO_PAYMENT, razorpay.get().uri("/v1/payments/{id}", razorpayPaymentId));
          ProviderPayment found = paymentIn(NO_PAYMENT, payment);
          if (!found.id().equals(razorpayPaymentId)) {
            throw unexpected(NO_PAYMENT, payment);
          }
          return found;
        });
  }

  @Override
  public List<ProviderPayment> paymentsOf(String razorpayOrderId) {
    refuseInsideATransaction();
    if (!ORDER_ID.matcher(razorpayOrderId).matches()) {
      throw new IllegalArgumentException("not the id of an order of Razorpay's");
    }
    return readAgainWhenLost(
        () -> {
          JsonNode answer = read(NO_PAYMENTS, razorpay.get().uri("/v1/orders/{id}/payments", razorpayOrderId));
          JsonNode items = answer.path("items");
          if (!items.isArray()) {
            throw unexpected(NO_PAYMENTS, null);
          }
          var found = new ArrayList<ProviderPayment>();
          for (JsonNode item : items) {
            ProviderPayment payment = paymentIn(NO_PAYMENTS, item);
            if (!payment.razorpayOrderId().equals(razorpayOrderId)) {
              throw unexpected(NO_PAYMENTS, item);
            }
            found.add(payment);
          }
          return List.copyOf(found);
        });
  }

  @Override
  public ProviderRefund refund(String razorpayPaymentId, Money amount, UUID refund) {
    refuseInsideATransaction();
    if (!PAYMENT_ID.matcher(razorpayPaymentId).matches()) {
      throw new IllegalArgumentException("not the id of a payment of Razorpay's");
    }
    // Only from the refund itself, so that every request for it carries exactly the same body and key.
    var asked = new LinkedHashMap<String, Object>();
    asked.put("amount", amount.paise());
    asked.put("speed", "normal");
    asked.put("receipt", refund.toString());
    String body = JSON.writeValueAsString(asked);
    // Safe to send again: Razorpay gives back the refund that the same key and body made.
    return readAgainWhenLost(
        () -> {
          JsonNode made =
              read(
                  NO_REFUND,
                  razorpay
                      .post()
                      .uri("/v1/payments/{id}/refund", razorpayPaymentId)
                      .header("X-Refund-Idempotency", refund.toString())
                      .contentType(MediaType.APPLICATION_JSON)
                      .body(body));
          ProviderRefund found = refundIn(NO_REFUND, made);
          if (!found.razorpayPaymentId().equals(razorpayPaymentId)
              || found.paise() != amount.paise()
              || !"INR".equals(found.currency())
              || !refund.toString().equals(found.receipt())) {
            throw unexpected(NO_REFUND, made);
          }
          return found;
        });
  }

  @Override
  public List<ProviderRefund> refundsOf(String razorpayPaymentId) {
    refuseInsideATransaction();
    if (!PAYMENT_ID.matcher(razorpayPaymentId).matches()) {
      throw new IllegalArgumentException("not the id of a payment of Razorpay's");
    }
    return readAgainWhenLost(
        () -> {
          JsonNode answer =
              read(
                  NO_REFUNDS,
                  razorpay.get().uri("/v1/payments/{id}/refunds?count={count}", razorpayPaymentId, MOST_REFUNDS));
          JsonNode items = answer.path("items");
          if (!items.isArray()) {
            throw unexpected(NO_REFUNDS, null);
          }
          var found = new ArrayList<ProviderRefund>();
          for (JsonNode item : items) {
            ProviderRefund refund = refundIn(NO_REFUNDS, item);
            if (!refund.razorpayPaymentId().equals(razorpayPaymentId)) {
              throw unexpected(NO_REFUNDS, item);
            }
            found.add(refund);
          }
          return List.copyOf(found);
        });
  }

  @Override
  public ProviderRefund fetchRefund(String razorpayRefundId) {
    refuseInsideATransaction();
    if (!REFUND_ID.matcher(razorpayRefundId).matches()) {
      throw new IllegalArgumentException("not the id of a refund of Razorpay's");
    }
    return readAgainWhenLost(
        () -> {
          JsonNode refund = read(NO_REFUND_STATE, razorpay.get().uri("/v1/refunds/{id}", razorpayRefundId));
          ProviderRefund found = refundIn(NO_REFUND_STATE, refund);
          if (!found.id().equals(razorpayRefundId)) {
            throw unexpected(NO_REFUND_STATE, refund);
          }
          return found;
        });
  }

  /** One refund as Razorpay wrote it, with every field that the shop reads of the form that Razorpay documents. */
  private static ProviderRefund refundIn(String failing, JsonNode refund) {
    String id = refund.path("id").asString("");
    String payment = refund.path("payment_id").asString("");
    JsonNode amount = refund.path("amount");
    String currency = refund.path("currency").asString("");
    JsonNode receipt = refund.path("receipt");
    ProviderRefund.State state =
        switch (refund.path("status").asString("")) {
          case "pending" -> ProviderRefund.State.PENDING;
          case "processed" -> ProviderRefund.State.PROCESSED;
          case "failed" -> ProviderRefund.State.FAILED;
          default -> null;
        };
    if (!refund.isObject()
        || !REFUND_ID.matcher(id).matches()
        || !PAYMENT_ID.matcher(payment).matches()
        || !amount.canConvertToLong()
        || !CURRENCY.matcher(currency).matches()
        || state == null
        || !(receipt.isNull() || receipt.isMissingNode() || receipt.isString())) {
      throw unexpected(failing, refund);
    }
    return new ProviderRefund(
        id, payment, amount.asLong(), currency, state, receipt.isString() ? receipt.asString() : null);
  }

  /**
   * A request that only reads, or that Razorpay gives back the same answer to, sent again, at most twice more, when the
   * connection failed or Razorpay was busy, and while the time to answer has not run out.
   */
  private <T> T readAgainWhenLost(Supplier<T> request) {
    long started = System.nanoTime();
    for (int tried = 1; ; tried++) {
      try {
        return request.get();
      } catch (GatewayFailure failure) {
        boolean soon = failure.kind() == Kind.UNREACHABLE || failure.kind() == Kind.BUSY;
        boolean inTime = System.nanoTime() - started < answerWithin.toNanos();
        if (!soon || !inTime || tried == MOST_TRIES || !paused(tried)) {
          throw failure;
        }
      }
    }
  }

  /** Waits a little, a different little each time so that many requests do not come back together. */
  private static boolean paused(int tried) {
    try {
      Thread.sleep((FIRST_PAUSE << (tried - 1)) + ThreadLocalRandom.current().nextLong(FIRST_PAUSE / 2));
      return true;
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** One payment as Razorpay wrote it, with every field that the shop reads of the form that Razorpay documents. */
  private static ProviderPayment paymentIn(String failing, JsonNode payment) {
    String id = payment.path("id").asString("");
    JsonNode amount = payment.path("amount");
    String order = payment.path("order_id").asString("");
    String currency = payment.path("currency").asString("");
    JsonNode created = payment.path("created_at");
    ProviderPayment.State state =
        switch (payment.path("status").asString("")) {
          case "created" -> ProviderPayment.State.PENDING;
          case "authorized" -> ProviderPayment.State.AUTHORIZED;
          case "failed" -> ProviderPayment.State.FAILED;
          case "captured" -> ProviderPayment.State.CAPTURED;
          case "refunded" -> ProviderPayment.State.REFUNDED;
          default -> null;
        };
    if (!payment.isObject()
        || !PAYMENT_ID.matcher(id).matches()
        || !ORDER_ID.matcher(order).matches()
        // Neither text nor a fraction of a paisa.
        || !amount.canConvertToLong()
        || !CURRENCY.matcher(currency).matches()
        || state == null
        // Seconds since 1970, as Razorpay writes every moment.
        || !created.isIntegralNumber()
        || !created.canConvertToLong()
        || created.asLong() < 0) {
      throw unexpected(failing, payment);
    }
    return new ProviderPayment(
        id, order, amount.asLong(), currency, state, Instant.ofEpochSecond(created.asLong()));
  }

  /** Sends one request, once, and reads the JSON object of a 2xx answer. Anything else is a failure. */
  private static JsonNode read(String failing, RestClient.RequestHeadersSpec<?> request) {
    String answer = send(failing, request);
    JsonNode found = readQuietly(answer == null ? new byte[0] : answer.getBytes(StandardCharsets.UTF_8));
    if (!found.isObject()) {
      throw unexpected(failing, null);
    }
    return found;
  }

  private static @Nullable String send(String failing, RestClient.RequestHeadersSpec<?> request) {
    try {
      return request
          .accept(MediaType.APPLICATION_JSON)
          .retrieve()
          .onStatus(
              HttpStatusCode::isError,
              (sent, response) -> {
                int status = response.getStatusCode().value();
                JsonNode error = readQuietly(response.getBody().readAllBytes());
                // 409: another request with the same idempotency key is at work, and Razorpay says to try again.
                boolean busy = status == 409 || status == 429 || status >= 500;
                throw failed(
                    failing,
                    busy ? Kind.BUSY : Kind.REFUSED,
                    status,
                    busy ? "razorpay_unavailable" : "razorpay_refused",
                    null,
                    error.path("error"));
              })
          .body(String.class);
    } catch (GatewayFailure failure) {
      throw failure;
    } catch (ResourceAccessException lost) {
      Kind kind =
          causedBy(lost, HttpConnectTimeoutException.class)
              ? Kind.UNREACHABLE
              : causedBy(lost, HttpTimeoutException.class) ? Kind.TIMED_OUT : Kind.UNREACHABLE;
      throw failed(failing, kind, null, "razorpay_unavailable", null, null);
    } catch (RuntimeException unreadable) {
      throw unexpected(failing, null);
    }
  }

  /** The JSON in these bytes, or a missing node for anything else, such as an empty body or a page of HTML. */
  static JsonNode readQuietly(byte[] text) {
    try {
      return text.length == 0 ? JSON.missingNode() : JSON.readTree(text);
    } catch (RuntimeException notJson) {
      return JSON.missingNode();
    }
  }

  private static boolean causedBy(Throwable failure, Class<? extends Throwable> kind) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (kind.isInstance(cause)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The failure, after its one line in the log: a warning when Razorpay may do it later, an error when it is a
   * mistake of ours or Razorpay said something that we did not ask for.
   *
   * @param failing what Razorpay did not do, for the log
   * @param answer Razorpay's order or payment, when it answered with one that was not what was asked
   * @param error Razorpay's {@code error} object, when it answered with one
   */
  private static GatewayFailure failed(
      String failing, Kind kind, Integer status, String event, JsonNode answer, JsonNode error) {
    var line =
        (kind == Kind.REFUSED || kind == Kind.UNEXPECTED ? LOG.atError() : LOG.atWarn())
            .addKeyValue("event", event)
            .addKeyValue("failure", kind.name());
    if (status != null) {
      line = line.addKeyValue("status", status);
    }
    if (error != null && error.isObject()) {
      for (String said : new String[] {"code", "reason", "field"}) {
        if (error.path(said).isString()) {
          line = line.addKeyValue("razorpay_" + said, error.path(said).asString());
        }
      }
    }
    if (answer != null) {
      line =
          line.addKeyValue("razorpay_status", answer.path("status").asString(""))
              .addKeyValue("razorpay_currency", answer.path("currency").asString(""));
    }
    line.log(failing);
    return new GatewayFailure(kind, failing + ": " + kind);
  }

  private static GatewayFailure unexpected(String failing, @Nullable JsonNode answer) {
    return failed(failing, Kind.UNEXPECTED, null, "razorpay_answer_unexpected", answer, null);
  }

  private static void refuseInsideATransaction() {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "Razorpay was called inside an open transaction. End the transaction first, then call Razorpay.");
    }
  }
}
