package com.polluxkart.media.internal.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.Headers;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

/** Talks to a stand-in for Amazon's storage on this computer. */
class S3PictureStoreTest {

  private static final byte[] JPEG = "made up".getBytes(StandardCharsets.UTF_8);

  record Request(String method, String path, Headers headers, String body) {}

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final CountDownLatch testIsOver = new CountDownLatch(1);
  private int status = 200;
  private boolean silent;
  private HttpServer amazon;

  @BeforeEach
  void start() throws IOException {
    amazon = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    amazon.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    amazon.createContext(
        "/",
        exchange -> {
          requests.add(
              new Request(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders(),
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
          if (silent) {
            try {
              testIsOver.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          exchange.sendResponseHeaders(status, -1);
          exchange.close();
        });
    amazon.start();
  }

  @AfterEach
  void stop() {
    testIsOver.countDown();
    amazon.stop(0);
  }

  @Test
  void storesAPictureThatBrowsersKeepForEver() throws IOException {
    store(Duration.ofSeconds(5)).put("abc-320.jpg", JPEG);

    assertThat(requests).hasSize(1);
    var request = requests.getFirst();
    assertThat(request.method()).isEqualTo("PUT");
    assertThat(request.path()).isEqualTo("/our-pictures/abc-320.jpg");
    assertThat(request.body()).contains("made up");
    assertThat(request.headers().getFirst("Content-Type")).isEqualTo("image/jpeg");
    assertThat(request.headers().getFirst("Cache-Control"))
        .isEqualTo("public, max-age=31536000, immutable");
    assertThat(request.headers().getFirst("Authorization"))
        .contains("/ap-south-1/s3/aws4_request");
  }

  @Test
  void aRefusalIsAnErrorAfterOneTry() {
    status = 503;

    assertThatThrownBy(() -> store(Duration.ofSeconds(5)).put("abc-320.jpg", JPEG))
        .isInstanceOf(IOException.class);

    assertThat(requests).hasSize(1);
  }

  @Test
  void silenceIsAnErrorToo() {
    silent = true;

    assertThatThrownBy(() -> store(Duration.ofMillis(300)).put("abc-320.jpg", JPEG))
        .isInstanceOf(IOException.class);
  }

  private S3PictureStore store(Duration longestWait) {
    return new S3PictureStore(
        "ap-south-1",
        "our-pictures",
        StaticCredentialsProvider.create(AwsBasicCredentials.create("made-up", "made-up")),
        URI.create("http://127.0.0.1:" + amazon.getAddress().getPort()),
        longestWait);
  }
}
