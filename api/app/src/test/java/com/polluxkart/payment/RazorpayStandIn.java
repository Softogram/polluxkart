package com.polluxkart.payment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The same stand-in for Razorpay as in the local shop ({@code infra/razorpay-stand-in/}), started once for
 * the whole test run. The shop's Razorpay adapter talks to {@link #address()} exactly as it talks to
 * Razorpay, and a test steers the stand-in with the other methods.
 *
 * <p>Its webhooks are held: a test reads them with {@link #events} and sends them to the shop itself, as
 * often, in the order and at the same moment as it wants. Its own receiver, the sink, takes those that it
 * sends by itself.
 */
public final class RazorpayStandIn {

  /** Plainly made up. A live configuration refuses them, because they do not begin with rzp_live_. */
  public static final String KEY_ID = "rzp_test_StandInOnly000";

  public static final String KEY_SECRET = "only-for-the-stand-in-of-razorpay";
  public static final String WEBHOOK_SECRET = "only-for-the-stand-in-webhooks";

  /** Inside its container, where the stand-in sends its webhooks: to its own receiver. */
  static final String SINK = "http://127.0.0.1:8070/_stub/sink";

  private static final Path FOLDER = Path.of("../../infra/razorpay-stand-in");
  private static final List<String> FILES =
      List.of("stand-in.mjs", "razorpay.mjs", "webhooks.mjs", "checkout.js", "window.html");

  private static final JsonMapper JSON = new JsonMapper();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  /** The image that the website is built on, so that the stand-in needs nothing more on the disk. */
  static final GenericContainer<?> SERVER = container();

  static {
    SERVER.start();
  }

  private RazorpayStandIn() {}

  private static GenericContainer<?> container() {
    var server =
        new GenericContainer<>("node:26-slim")
            .withEnv(
                Map.of(
                    "RAZORPAY_KEY_ID", KEY_ID,
                    "RAZORPAY_KEY_SECRET", KEY_SECRET,
                    "RAZORPAY_WEBHOOK_SECRET", WEBHOOK_SECRET,
                    "RAZORPAY_WEBHOOK_ADDRESS", SINK,
                    "RAZORPAY_WEBHOOKS", "held"))
            .withCommand("node", "/stub/stand-in.mjs")
            .withCreateContainerCmdModifier(command -> command.withUser("node"))
            .withExposedPorts(8070)
            .waitingFor(Wait.forHttp("/_stub/health"));
    for (String file : FILES) {
      server = server.withCopyFileToContainer(MountableFile.forHostPath(FOLDER.resolve(file)), "/stub/" + file);
    }
    return server;
  }

  /** In place of {@code https://api.razorpay.com}. */
  public static String address() {
    return "http://localhost:" + SERVER.getFirstMappedPort();
  }

  /** Points the program's Razorpay adapter at the stand-in, with the keys of the tests' settings. */
  public static final class Connect implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      TestPropertyValues.of("polluxkart.razorpay.address=" + address()).applyTo(context);
    }
  }

  /** Forgets every fault, so that the next test meets a stand-in that answers. */
  public static void answerAgain() {
    control("DELETE", "/_stub/faults", null);
  }

  /** The next request to this address of Razorpay's API, by this method, meets a fault: {@code status}, {@code delay_ms} or {@code drop}. */
  public static void fault(String method, String path, Map<String, ?> fault) {
    var asked = new HashMap<String, Object>(fault);
    asked.put("method", method);
    asked.put("path", path);
    control("POST", "/_stub/faults", asked);
  }

  /** An answer: its status, its exact text, and that text read as JSON. */
  public record Answer(int status, String text, JsonNode json) {

    public String error() {
      return json.path("error").path("description").asString();
    }
  }

  /** A call of Razorpay's API, with the stand-in's keys. */
  public static Answer api(String method, String path, Object body) {
    return api(method, path, body, Map.of());
  }

  public static Answer api(String method, String path, Object body, Map<String, String> headers) {
    String key = Base64.getEncoder().encodeToString((KEY_ID + ":" + KEY_SECRET).getBytes(StandardCharsets.UTF_8));
    var all = new HashMap<>(headers);
    all.putIfAbsent("Authorization", "Basic " + key);
    return send(method, path, body, all);
  }

  /** Any request, with exactly these headers. */
  public static Answer send(String method, String path, Object body, Map<String, String> headers) {
    var request = HttpRequest.newBuilder(URI.create(address() + path));
    headers.forEach(request::header);
    if (body == null) {
      request.method(method, BodyPublishers.noBody());
    } else {
      String text = body instanceof String raw ? raw : JSON.writeValueAsString(body);
      request.header("Content-Type", "application/json").method(method, BodyPublishers.ofString(text));
    }
    try {
      var answer = CLIENT.send(request.build(), BodyHandlers.ofString());
      String text = answer.body();
      return new Answer(answer.statusCode(), text, text.isEmpty() ? JSON.missingNode() : JSON.readTree(text));
    } catch (Exception e) {
      throw new AssertionError("the stand-in for Razorpay did not answer " + method + " " + path, e);
    }
  }

  /** A control of the stand-in, which must work. */
  public static JsonNode control(String method, String path, Object body) {
    Answer answer = send(method, path, body, Map.of());
    if (answer.status() != 200) {
      throw new AssertionError(method + " " + path + " answered " + answer.status() + ": " + answer.text());
    }
    return answer.json();
  }

  /** A new order, as the shop creates one before it opens Razorpay's window. */
  public static JsonNode order(long amount) {
    Answer answer = api("POST", "/v1/orders", Map.of("amount", amount, "currency", "INR"));
    if (answer.status() != 200) {
      throw new AssertionError("no order: " + answer.text());
    }
    return answer.json();
  }

  /**
   * A shopper pays for the order in Razorpay's window. {@code choice} names an {@code outcome} (captured,
   * authorized, failed or pending), a {@code method} (upi, card, netbanking or wallet), and if wanted a
   * {@code reason}, another {@code amount} or {@code currency}, or a wrong {@code signature}.
   *
   * @return the {@code payment}, and what the window gives the page: {@code checkout} or {@code error}
   */
  public static JsonNode pay(String orderId, Map<String, ?> choice) {
    return control("POST", "/_stub/orders/" + orderId + "/payments", choice);
  }

  /** A payment that waited, or was only authorized, moves on: captured, or failed. */
  public static void settle(String paymentId, String outcome) {
    control("POST", "/_stub/payments/" + paymentId + "/settle", Map.of("outcome", outcome));
  }

  /** The signature that Razorpay's window reports with a payment of this order of Razorpay's. */
  public static String signed(String orderId, String paymentId) {
    return Hmac.of(KEY_SECRET, orderId + "|" + paymentId);
  }

  /** The signature that Razorpay sends with a message of these bytes: signed with the webhook secret (#140). */
  public static String signedMessage(byte[] body) {
    return Hmac.of(WEBHOOK_SECRET, body);
  }

  /** A signature of these bytes with another secret, as a forger who has the wrong one makes it. */
  public static String signedWith(String secret, byte[] body) {
    return Hmac.of(secret, body);
  }

  /** What Razorpay would have sent the shop about this payment, oldest first. */
  public static List<JsonNode> events(String paymentId) {
    return list(control("GET", "/_stub/events?payment_id=" + paymentId, null));
  }

  /** Every refund of this payment that the stand-in made, with the idempotency key it came with. */
  public static List<JsonNode> refunds(String paymentId) {
    return list(control("GET", "/_stub/refunds?payment_id=" + paymentId, null));
  }

  static List<JsonNode> list(JsonNode array) {
    var items = new ArrayList<JsonNode>();
    array.forEach(items::add);
    return items;
  }
}
