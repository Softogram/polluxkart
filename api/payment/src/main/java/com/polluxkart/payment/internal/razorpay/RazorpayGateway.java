package com.polluxkart.payment.internal.razorpay;

import com.polluxkart.payment.internal.GatewayFailure;
import com.polluxkart.payment.internal.GatewayFailure.Kind;
import com.polluxkart.payment.internal.PaymentGateway;
import com.polluxkart.shared.Money;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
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
 * <p>Every request has both time limits, and none is sent twice by itself. The key secret goes into the header of
 * each request and nowhere else. A failure is logged with its kind and status, and with Razorpay's {@code code},
 * {@code reason} and {@code field} when it says them; never with Razorpay's {@code description}, which may change its
 * words, nor with what was sent.
 */
@Component
public class RazorpayGateway implements PaymentGateway {

  private static final Logger LOG = LoggerFactory.getLogger(RazorpayGateway.class);

  /** As Razorpay writes the id of an order. */
  private static final Pattern ORDER_ID = Pattern.compile("order_[A-Za-z0-9]{14}");

  private static final JsonMapper JSON = new JsonMapper();

  private final String keyId;
  private final RestClient razorpay;

  RazorpayGateway(RazorpaySettings settings) {
    this.keyId = settings.keyId();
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
    String answer = send("/v1/orders", asked);

    JsonNode order = read(answer);
    String id = order.path("id").asString("");
    long paise = order.path("amount").asLong(-1);
    if (!ORDER_ID.matcher(id).matches()
        || paise != amount.paise()
        || !"INR".equals(order.path("currency").asString(""))
        || !"created".equals(order.path("status").asString(""))
        || !receipt.toString().equals(order.path("receipt").asString(""))) {
      throw failed(Kind.UNEXPECTED, null, "razorpay_answer_unexpected", order, null);
    }
    return new ProviderOrder(id, new Money(paise));
  }

  /** Sends one POST, once. A 2xx answer comes back as its text, anything else as a failure. */
  private String send(String path, Map<String, Object> body) {
    try {
      return razorpay
          .post()
          .uri(path)
          .contentType(MediaType.APPLICATION_JSON)
          .accept(MediaType.APPLICATION_JSON)
          .body(JSON.writeValueAsString(body))
          .retrieve()
          .onStatus(
              HttpStatusCode::isError,
              (request, response) -> {
                int status = response.getStatusCode().value();
                JsonNode error = readQuietly(response.getBody().readAllBytes());
                boolean busy = status == 429 || status >= 500;
                throw failed(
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
      throw failed(kind, null, "razorpay_unavailable", null, null);
    } catch (RuntimeException unexpected) {
      throw failed(Kind.UNEXPECTED, null, "razorpay_answer_unexpected", null, null);
    }
  }

  private static JsonNode read(String answer) {
    JsonNode order = readQuietly(answer == null ? new byte[0] : answer.getBytes(StandardCharsets.UTF_8));
    if (!order.isObject()) {
      throw failed(Kind.UNEXPECTED, null, "razorpay_answer_unexpected", null, null);
    }
    return order;
  }

  private static JsonNode readQuietly(byte[] text) {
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
   * @param answer Razorpay's order, when it answered with one that was not what was asked
   * @param error Razorpay's {@code error} object, when it answered with one
   */
  private static GatewayFailure failed(
      Kind kind, Integer status, String event, JsonNode answer, JsonNode error) {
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
    line.log("Razorpay did not create its order");
    return new GatewayFailure(kind, "Razorpay did not create its order: " + kind);
  }

  private static void refuseInsideATransaction() {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "Razorpay was called inside an open transaction. End the transaction first, then call Razorpay.");
    }
  }
}
