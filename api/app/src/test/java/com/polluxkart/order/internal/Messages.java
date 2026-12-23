package com.polluxkart.order.internal;

import com.polluxkart.Browser.Answer;
import com.polluxkart.payment.RazorpayStandIn;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Razorpay's messages to the shop (#140), as the tests post them: the stand-in's own, with their exact bytes, from a
 * stranger on the internet with no session and no CSRF token, as Razorpay's servers are.
 */
final class Messages {

  static final String ADDRESS = "/api/v1/webhooks/razorpay";

  private static final JsonMapper JSON = new JsonMapper();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  /**
   * One message.
   *
   * @param id the header X-Razorpay-Event-Id, or null for none
   * @param signature the header X-Razorpay-Signature, or null for none
   */
  record Message(@Nullable String id, String event, String body, @Nullable String signature) {

    byte[] bytes() {
      return body.getBytes(StandardCharsets.UTF_8);
    }

    Message withId(@Nullable String other) {
      return new Message(other, event, body, signature);
    }

    Message withSignature(@Nullable String other) {
      return new Message(id, event, body, other);
    }

    /** Other bytes, with the signature as it came. */
    Message withBody(String other) {
      return new Message(id, event, other, signature);
    }

    /** What the shopper gave Razorpay, which the message holds: their email address and phone number. */
    List<String> personal() {
      JsonNode payment;
      try {
        payment = JSON.readTree(body).path("payload").path("payment").path("entity");
      } catch (RuntimeException notJson) {
        return List.of();
      }
      return List.of(payment.path("email").asString(""), payment.path("contact").asString("")).stream()
          .filter(value -> !value.isBlank())
          .toList();
    }
  }

  private final int port;
  private final JdbcTemplate database;

  /** Each message that this helper posted, for the check that no log line holds one. */
  private final List<Message> posted = Collections.synchronizedList(new ArrayList<>());

  Messages(int port, JdbcTemplate database) {
    this.port = port;
    this.database = database;
  }

  /** What Razorpay sent about this payment until now, oldest first. */
  static List<Message> of(String payment) {
    return RazorpayStandIn.events(payment).stream()
        .map(
            event ->
                new Message(
                    event.required("id").asString(),
                    event.required("event").asString(),
                    event.required("body").asString(),
                    event.required("signature").asString()))
        .toList();
  }

  /** The one message of this event about this payment. */
  static Message of(String payment, String event) {
    List<Message> found = of(payment).stream().filter(message -> message.event().equals(event)).toList();
    if (found.size() != 1) {
      throw new AssertionError("not one " + event + " of " + payment + ": " + found);
    }
    return found.getFirst();
  }

  /** A message that Razorpay signed, with a new event id. */
  static Message signed(String event, String body) {
    return new Message(newEventId(), event, body, RazorpayStandIn.signedMessage(body.getBytes(StandardCharsets.UTF_8)));
  }

  static String newEventId() {
    return "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
  }

  Answer post(Message message) {
    posted.add(message);
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Content-Type", "application/json");
    if (message.id() != null) {
      headers.put("X-Razorpay-Event-Id", message.id());
    }
    if (message.signature() != null) {
      headers.put("X-Razorpay-Signature", message.signature());
    }
    return send(message.bytes(), headers);
  }

  /** Every message posted so far by this helper. */
  List<Message> posted() {
    return List.copyOf(posted);
  }

  /** Exactly these bytes, with exactly these headers. */
  Answer send(byte[] body, Map<String, String> headers) {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + ADDRESS))
            .POST(BodyPublishers.ofByteArray(body));
    headers.forEach(request::header);
    try {
      var answer = CLIENT.send(request.build(), BodyHandlers.ofString());
      String text = answer.body();
      String code = text.startsWith("{") ? JSON.readTree(text).path("code").asString("") : "";
      return new Answer(answer.statusCode(), code, text, null);
    } catch (IOException failed) {
      throw new IllegalStateException("the shop did not answer", failed);
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("stopped", stopped);
    }
  }

  /** The rows kept about this payment, oldest first. */
  List<Map<String, Object>> rowsOf(String payment) {
    return database.queryForList(
        "SELECT * FROM payment.payment_events WHERE razorpay_payment_id = ? ORDER BY received_at, id", payment);
  }

  /** The rows kept with exactly these bytes: one at most, by the unique rule of their hash. */
  List<Map<String, Object>> rowsWith(byte[] body) {
    return database.queryForList("SELECT * FROM payment.payment_events WHERE body = ?", (Object) body);
  }

  List<Map<String, Object>> rowsWith(Message message) {
    return rowsWith(message.bytes());
  }
}
