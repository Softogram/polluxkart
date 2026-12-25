package com.polluxkart;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Plays Sentry: writes down every byte that it gets, and answers as a test wants. Nothing goes to the real one. */
final class SentryStandIn implements AutoCloseable {

  /** Plainly made up, in the form of a real one. */
  static final String KEY = "5e".repeat(16);

  static final String COMMIT = "c0ffee".repeat(6) + "c0ff";

  private static final JsonMapper JSON = new JsonMapper();

  /** How it answers. */
  enum Mood {
    TAKES_IT,
    /** Is slower than the errors come. */
    TAKES_ITS_TIME,
    WANTS_NO_MORE,
    BREAKS,
    /** Names another address, and again there. */
    SENDS_ELSEWHERE,
    SAYS_NOTHING,
    /** Begins an answer and never ends it. */
    STOPS_HALFWAY
  }

  /**
   * One request, whole.
   *
   * @param raw everything in it, to look for what must not be there
   */
  record Received(String address, Map<String, List<String>> headers, String body, String raw) {

    /** The third line: the report itself. */
    JsonNode report() {
      return JSON.readTree(body.split("\n")[2]);
    }

    JsonNode tag(String name) {
      return report().path("tags").path(name);
    }
  }

  private final HttpServer server;
  private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
  private volatile Mood mood = Mood.TAKES_IT;
  private volatile String retryAfter;

  SentryStandIn() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", this::answer);
    server.start();
  }

  private void answer(HttpExchange exchange) throws IOException {
    // Before anybody sees the report. The next test may change both as soon as it does.
    Mood now = mood;
    String seconds = retryAfter;
    var headers = Map.copyOf(exchange.getRequestHeaders());
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    String address = exchange.getRequestMethod() + " " + exchange.getRequestURI();
    received.add(new Received(address, headers, body, address + "\n" + headers + "\n" + body));
    switch (now) {
      case TAKES_IT -> end(exchange, 200);
      case TAKES_ITS_TIME -> {
        rest();
        end(exchange, 200);
      }
      case BREAKS -> end(exchange, 500);
      case SENDS_ELSEWHERE -> {
        exchange.getResponseHeaders().set("Location", "/elsewhere");
        end(exchange, 307);
      }
      case WANTS_NO_MORE -> {
        if (seconds != null) {
          exchange.getResponseHeaders().set("Retry-After", seconds);
        }
        end(exchange, 429);
      }
      case STOPS_HALFWAY -> {
        exchange.sendResponseHeaders(200, 1000);
        exchange.getResponseBody().write('{');
        exchange.getResponseBody().flush();
      }
      case SAYS_NOTHING -> {}
    }
  }

  private static void rest() {
    try {
      Thread.sleep(20);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void end(HttpExchange exchange, int status) throws IOException {
    exchange.sendResponseHeaders(status, -1);
    exchange.close();
  }

  /** Where the shop's project is, in place of Sentry's EU region. */
  String address() {
    return "http://" + KEY + "@127.0.0.1:" + server.getAddress().getPort() + "/42";
  }

  void be(Mood mood) {
    this.mood = mood;
    this.retryAfter = null;
  }

  /** Wants no more reports for so many seconds. */
  void wantNoMoreFor(String seconds) {
    this.mood = Mood.WANTS_NO_MORE;
    this.retryAfter = seconds;
  }

  /** The next report. One that does not come fails the test. */
  Received next() {
    try {
      Received next = received.poll(15, TimeUnit.SECONDS);
      if (next == null) {
        throw new AssertionError("no report came");
      }
      return next;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError("no report came", e);
    }
  }

  /** What has come by now and nobody has looked at, and forgets it. */
  List<Received> waiting() {
    var waiting = new ArrayList<Received>();
    received.drainTo(waiting);
    return waiting;
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
