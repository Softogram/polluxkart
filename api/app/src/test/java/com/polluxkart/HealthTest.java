package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

/** The whole program, with a database that can be taken away. */
class HealthTest {

  private static final String UP = "200 {\"status\":\"UP\"}";
  private static final String DOWN = "503 {\"status\":\"DOWN\"}";

  private static final MovableClock CLOCK = new MovableClock();

  private static DatabaseDoor door;
  private static ConfigurableApplicationContext shop;
  private static HttpClient client;

  @BeforeAll
  static void openTheShop() throws IOException {
    door = new DatabaseDoor(TestDatabase.shared());
    shop =
        new SpringApplicationBuilder(PolluxKartApplication.class)
            .initializers(
                (GenericApplicationContext context) ->
                    context.registerBean(
                        "testClock", Clock.class, () -> CLOCK, bean -> bean.setPrimary(true)))
            .run("--server.port=0", "--polluxkart.database.url=" + door.url());
    client = HttpClient.newHttpClient();
  }

  @AfterAll
  static void closeTheShop() throws IOException {
    client.close();
    shop.close();
    door.close();
  }

  @BeforeEach
  void startWithAWorkingDatabase() {
    bringTheDatabaseBack();
  }

  @Test
  void everythingIsUpWhenTheDatabaseAnswers() throws Exception {
    assertThat(store("/api/v1/health")).isEqualTo(UP);
    assertThat(internal("/actuator/health/readiness")).isEqualTo(UP);
    assertThat(internal("/actuator/health/liveness")).isEqualTo(UP);
  }

  @Test
  void aStoppedDatabaseIsReportedAndDoesNotCallForARestart() throws Exception {
    door.shut();
    forgetTheLastAnswer();

    assertThat(store("/api/v1/health")).isEqualTo(DOWN);
    assertThat(internal("/actuator/health/readiness")).isEqualTo(DOWN);
    assertThat(internal("/actuator/health/liveness")).isEqualTo(UP);

    bringTheDatabaseBack();
    assertThat(internal("/actuator/health/readiness")).isEqualTo(UP);
  }

  /** Who is asking is the first thing that we look up, before any controller could explain the failure. */
  @Test
  void whoIsSignedInLearnsThatTheShopIsDown() {
    var browser = new Browser(storePort()).with("somebody");
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");

    door.shut();

    assertThat(browser.get("/api/v1/me").code()).isEqualTo("service_unavailable");
  }

  /** The request itself has a time limit, so a check that waits for ever fails here. */
  @Test
  void aSilentDatabaseIsReportedToo() throws Exception {
    door.goSilent();
    forgetTheLastAnswer();

    assertThat(store("/api/v1/health")).isEqualTo(DOWN);
    assertThat(internal("/actuator/health/liveness")).isEqualTo(UP);
  }

  /** The program says so itself while it starts and while it shuts down. */
  @Test
  void aProgramThatTakesNoVisitorsIsNotUp() throws Exception {
    AvailabilityChangeEvent.publish(shop, ReadinessState.REFUSING_TRAFFIC);
    forgetTheLastAnswer();
    try {
      assertThat(store("/api/v1/health")).isEqualTo(DOWN);
      assertThat(internal("/actuator/health/readiness"))
          .isEqualTo("503 {\"status\":\"OUT_OF_SERVICE\"}");
      assertThat(internal("/actuator/health/liveness")).isEqualTo(UP);
    } finally {
      AvailabilityChangeEvent.publish(shop, ReadinessState.ACCEPTING_TRAFFIC);
    }
  }

  /** Some of these show passwords and session tokens. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "/env",
        "/configprops",
        "/heapdump",
        "/threaddump",
        "/beans",
        "/loggers",
        "/metrics",
        "/mappings",
        "/info",
        "/shutdown"
      })
  void nothingButHealthIsOffered(String endpoint) throws Exception {
    assertThat(internal("/actuator" + endpoint)).startsWith("401");
    assertThat(store("/actuator" + endpoint)).startsWith("401");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "/readiness", "/liveness"})
  void theInternalChecksAreNotOnThePublicPort(String check) throws Exception {
    assertThat(store("/actuator/health" + check)).startsWith("404");
  }

  /** A wrong line in the server's setup could publish the port, and still nobody could reach it. */
  @Test
  void theInternalPortAnswersOnlyTheMachineItself() throws Exception {
    var address =
        NetworkInterface.networkInterfaces()
            .flatMap(NetworkInterface::inetAddresses)
            .filter(found -> found instanceof Inet4Address && !found.isLoopbackAddress())
            .findFirst();
    assertThat(address)
        .as("an address of this computer in a network. Without Wi-Fi or a cable there is none to try")
        .isPresent();

    try (var socket = new Socket()) {
      assertThatThrownBy(
              () -> socket.connect(new InetSocketAddress(address.get(), internalPort()), 2000))
          .isInstanceOf(IOException.class);
    }
  }

  /**
   * The store recovers by itself, but not always at the first check: each one may meet a connection that
   * broke a moment ago, and throws it away.
   */
  private static void bringTheDatabaseBack() {
    door.open();
    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () -> {
              forgetTheLastAnswer();
              assertThat(store("/api/v1/health")).isEqualTo(UP);
            });
  }

  private static void forgetTheLastAnswer() {
    CLOCK.advance(StoreHealth.KEEP_FOR);
  }

  private static int storePort() {
    return shop.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
  }

  private static int internalPort() {
    return shop.getEnvironment().getRequiredProperty("local.management.port", Integer.class);
  }

  private static String internal(String path) throws Exception {
    return get(internalPort(), path);
  }

  private static String store(String path) throws Exception {
    return get(storePort(), path);
  }

  private static String get(int port, String path) throws Exception {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(10))
            .build();
    var response = client.send(request, HttpResponse.BodyHandlers.ofString());
    return response.statusCode() + " " + response.body();
  }
}
