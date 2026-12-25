package com.polluxkart.invoice.internal.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

/** F1 to F6 of the test plan: a folder on this computer, and a stand-in for Amazon's storage. */
class InvoiceStoreTest {

  private static final byte[] PDF = "made up".getBytes(StandardCharsets.UTF_8);
  private static final String NAME = "ab12.pdf";

  record Request(String method, String path, Headers headers, String body) {}

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final CountDownLatch testIsOver = new CountDownLatch(1);
  private int status = 200;
  private byte[] answer = new byte[0];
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
          exchange.sendResponseHeaders(status, answer.length == 0 ? -1 : answer.length);
          exchange.getResponseBody().write(answer);
          exchange.close();
        });
    amazon.start();
  }

  @AfterEach
  void stop() {
    testIsOver.countDown();
    amazon.stop(0);
  }

  /** F1. */
  @Test
  void aFolderGivesBackWhatItGot(@TempDir Path folder) throws IOException {
    InvoiceStore store = InvoiceStore.at(folder.resolve("invoices").toUri());

    store.put(NAME, PDF);
    store.put(NAME, PDF);

    assertThat(store.get(NAME)).isEqualTo(PDF);
    try (var files = Files.list(folder.resolve("invoices"))) {
      assertThat(files).as("no half file stays").containsExactly(folder.resolve("invoices").resolve(NAME));
    }
  }

  /** F2: the pictures of products are for everybody, and these are not. */
  @Test
  void onlyTheApisOwnUserReadsAFile(@TempDir Path folder) throws IOException {
    InvoiceStore.at(folder.toUri()).put(NAME, PDF);

    assertThat(Files.getPosixFilePermissions(folder.resolve(NAME)))
        .containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
  }

  /** F3. */
  @Test
  void aMissingFileIsAnError(@TempDir Path folder) {
    assertThatThrownBy(() -> InvoiceStore.at(folder.toUri()).get(NAME)).isInstanceOf(IOException.class);
  }

  /** F4: nothing in the request makes the file public, or lets anything on the way keep it. */
  @Test
  void amazonStoresAPrivateFile() throws IOException {
    amazonStore(Duration.ofSeconds(5)).put(NAME, PDF);

    assertThat(requests).hasSize(1);
    var request = requests.getFirst();
    assertThat(request.method()).isEqualTo("PUT");
    assertThat(request.path()).isEqualTo("/our-invoices/ab12.pdf");
    assertThat(request.body()).contains("made up");
    assertThat(request.headers().getFirst("Content-Type")).isEqualTo("application/pdf");
    assertThat(request.headers()).doesNotContainKeys("X-amz-acl", "Cache-control");
    assertThat(request.headers().getFirst("Authorization")).contains("/ap-south-1/s3/aws4_request");
  }

  /** F5. */
  @Test
  void amazonGivesTheFileBack() throws IOException {
    answer = PDF;

    assertThat(amazonStore(Duration.ofSeconds(5)).get(NAME)).isEqualTo(PDF);

    assertThat(requests).hasSize(1);
    assertThat(requests.getFirst().method()).isEqualTo("GET");
    assertThat(requests.getFirst().path()).isEqualTo("/our-invoices/ab12.pdf");
  }

  /** F6: one try each, and an end to the waiting. Whoever needs the file asks again. */
  @Test
  void aRefusalAndSilenceAreErrors() {
    status = 503;
    assertThatThrownBy(() -> amazonStore(Duration.ofSeconds(5)).put(NAME, PDF)).isInstanceOf(IOException.class);
    status = 404;
    assertThatThrownBy(() -> amazonStore(Duration.ofSeconds(5)).get(NAME)).isInstanceOf(IOException.class);
    assertThat(requests).hasSize(2);

    silent = true;
    assertThatThrownBy(() -> amazonStore(Duration.ofMillis(300)).put(NAME, PDF)).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> amazonStore(Duration.ofMillis(300)).get(NAME)).isInstanceOf(IOException.class);
  }

  private S3InvoiceStore amazonStore(Duration longestWait) {
    return new S3InvoiceStore(
        "ap-south-1",
        "our-invoices",
        StaticCredentialsProvider.create(AwsBasicCredentials.create("made-up", "made-up")),
        URI.create("http://127.0.0.1:" + amazon.getAddress().getPort()),
        longestWait);
  }
}
