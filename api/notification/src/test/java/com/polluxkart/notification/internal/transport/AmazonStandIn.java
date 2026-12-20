package com.polluxkart.notification.internal.transport;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A stand-in for Amazon's services on this computer, which answers the way Amazon describes it. */
final class AmazonStandIn implements AutoCloseable {

  /**
   * @param action what is asked for, where the address alone does not say it
   * @param rights the signature, which names the region and the service
   */
  record Request(String path, @Nullable String action, String rights, JsonNode body) {}

  final List<Request> requests = new CopyOnWriteArrayList<>();
  int status = 200;
  String error = "";
  String answer = "{}";
  boolean silent;

  private final CountDownLatch testIsOver = new CountDownLatch(1);
  private final HttpServer server;

  AmazonStandIn() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext(
        "/",
        exchange -> {
          requests.add(
              new Request(
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders().getFirst("X-Amz-Target"),
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  new JsonMapper().readTree(exchange.getRequestBody())));
          if (silent) {
            try {
              testIsOver.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          byte[] body = answer.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          if (!error.isEmpty()) {
            exchange.getResponseHeaders().add("x-amzn-ErrorType", error);
          }
          exchange.sendResponseHeaders(status, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
  }

  Amazon amazon(Duration longestWait) {
    return new Amazon(
        "ap-south-1",
        StaticCredentialsProvider.create(AwsBasicCredentials.create("made-up", "made-up")),
        URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
        longestWait);
  }

  @Override
  public void close() {
    testIsOver.countDown();
    server.stop(0);
  }
}
