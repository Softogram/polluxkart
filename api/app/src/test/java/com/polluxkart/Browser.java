package com.polluxkart;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the API as a visitor's browser does. It keeps the cookies that it gets, and shows with every change
 * that it comes from our own pages. It does not go by itself to where an answer leads.
 */
public final class Browser {

  private static final JsonMapper JSON = new JsonMapper();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();
  private static final String SESSION = "__Host-pk_session";

  /** The code and the waiting time are null when there is none. */
  public record Answer(int status, String code, String body, String retryAfter) {}

  private final int port;
  private final String connection;
  private final Map<String, String> cookies = new TreeMap<>(Map.of("__Host-XSRF-TOKEN", "same-in-both"));
  private String userAgent = "a test";
  private List<String> cookiesOfLastAnswer = List.of();
  private String pageOfLastAnswer;
  private String idOfLastAnswer;
  private HttpHeaders headersOfLastAnswer;

  public Browser(int port) {
    this(port, null);
  }

  /** From an internet connection with this address, and so with limits. */
  public Browser(int port, String connection) {
    this.port = port;
    this.connection = connection;
  }

  public Answer get(String path) {
    return send(request(path).GET());
  }

  public Answer delete(String path) {
    return send(request(path).header("X-XSRF-TOKEN", "same-in-both").DELETE());
  }

  public Answer post(String path, Map<String, ?> body) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  /** Counts once, however often it is sent with the same key. */
  public Answer postOnce(String path, String idempotencyKey, Map<String, ?> body) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", idempotencyKey)
            .POST(BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  public Answer put(String path, Map<String, ?> body) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", "application/json")
            .PUT(BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  public Answer patch(String path, Map<String, ?> body) {
    return call("PATCH", path, JSON.writeValueAsString(body));
  }

  /** With a body exactly as given, such as one that no form of ours would send. */
  public Answer call(String method, String path, String json) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", "application/json")
            .method(method, BodyPublishers.ofString(json)));
  }

  /** Sends a file. The browser says how long it is, if the body knows it. */
  public Answer upload(String path, String type, BodyPublisher file) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", type)
            .POST(file));
  }

  /** Puts a file in the place of the one before. */
  public Answer replace(String path, String type, byte[] file) {
    return send(
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", type)
            .PUT(BodyPublishers.ofByteArray(file)));
  }

  /** A file as it is, which would not survive as a text. */
  public byte[] download(String path) {
    return download(path, request(path).GET());
  }

  /** A file that the API makes when it is asked with this body. */
  public byte[] downloadWith(String path, Map<String, ?> body) {
    return download(
        path,
        request(path)
            .header("X-XSRF-TOKEN", "same-in-both")
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  private byte[] download(String path, HttpRequest.Builder request) {
    try {
      var answer = CLIENT.send(request.build(), BodyHandlers.ofByteArray());
      if (answer.statusCode() != 200) {
        throw new AssertionError(path + " answers " + answer.statusCode());
      }
      headersOfLastAnswer = answer.headers();
      return answer.body();
    } catch (IOException e) {
      throw new AssertionError("no answer", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError("no answer", e);
    }
  }

  /** With any method, and with a body that says nothing. */
  public Answer call(String method, String path) {
    return call(method, path, "{}");
  }

  /** What the cookie holds now, or nothing. */
  public String session() {
    return cookies.getOrDefault(SESSION, "");
  }

  /** What this cookie holds now, or null. */
  public String cookie(String name) {
    return cookies.get(name);
  }

  /** As if this browser had kept a cookie with this value, such as one made up. */
  public Browser withCookie(String name, String value) {
    cookies.put(name, value);
    return this;
  }

  /** As if another website had sent the request, which cannot read the token that every change repeats. */
  public Browser withoutCsrfCookie() {
    cookies.remove("__Host-XSRF-TOKEN");
    return this;
  }

  public Browser with(String otherSession) {
    cookies.put(SESSION, otherSession);
    return this;
  }

  /** All cookies of another browser, as if somebody had stolen them. */
  public Browser withCookiesOf(Browser other) {
    cookies.putAll(other.cookies);
    return this;
  }

  /** What it says about itself with every request. */
  public Browser calling(String itself) {
    this.userAgent = itself;
    return this;
  }

  public List<String> cookiesOfLastAnswer() {
    return cookiesOfLastAnswer;
  }

  /** Where the last answer leads, or null. */
  public String pageOfLastAnswer() {
    return pageOfLastAnswer;
  }

  /** The id that leads to the log lines of the last request. */
  public String idOfLastAnswer() {
    return idOfLastAnswer;
  }

  /** Every value of this header of the last answer, such as what a browser may keep of it. */
  public List<String> headerOfLastAnswer(String name) {
    return headersOfLastAnswer.allValues(name);
  }

  /** Two calls at the same moment, to see that they do not get in each other's way. */
  public static List<Answer> atOnce(Supplier<Answer> one, Supplier<Answer> other)
      throws Exception {
    var start = new CyclicBarrier(2);
    var answers = new ArrayList<Answer>();
    try (var two = Executors.newFixedThreadPool(2)) {
      List<Future<Answer>> running =
          List.of(one, other).stream()
              .map(
                  call ->
                      two.submit(
                          () -> {
                            start.await();
                            return call.get();
                          }))
              .toList();
      for (Future<Answer> answer : running) {
        answers.add(answer.get());
      }
    }
    return answers;
  }

  private HttpRequest.Builder request(String path) {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", userAgent)
            .header(
                "Cookie",
                cookies.entrySet().stream()
                    .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                    .collect(Collectors.joining("; ")));
    return connection == null ? request : request.header("X-Forwarded-For", connection);
  }

  private Answer send(HttpRequest.Builder request) {
    HttpResponse<String> answer;
    try {
      answer = CLIENT.send(request.build(), BodyHandlers.ofString());
    } catch (Exception e) {
      throw new AssertionError("no answer", e);
    }
    cookiesOfLastAnswer = answer.headers().allValues("Set-Cookie");
    for (String cookie : cookiesOfLastAnswer) {
      int equals = cookie.indexOf('=');
      cookies.put(cookie.substring(0, equals), cookie.substring(equals + 1, cookie.indexOf(';')));
    }
    headersOfLastAnswer = answer.headers();
    idOfLastAnswer = answer.headers().firstValue("X-Request-Id").orElse(null);
    pageOfLastAnswer = answer.headers().firstValue("Location").orElse(null);
    // The server itself refuses some addresses before our program sees them, with a page of its own.
    String code =
        answer.statusCode() < 400 || answer.body().startsWith("<")
            ? null
            : JSON.readTree(answer.body()).path("code").asString();
    return new Answer(
        answer.statusCode(),
        code,
        answer.body(),
        answer.headers().firstValue("Retry-After").orElse(null));
  }
}
