package com.polluxkart;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.json.JsonMapper;

/**
 * The same stand-in for Google as in the local shop, started once for the whole test run. It believes
 * whatever somebody says about themselves, and checks everything that the shop does as Google would.
 */
public final class GoogleStandIn {

  private static final JsonMapper JSON = new JsonMapper();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  private static final GenericContainer<?> SERVER =
      new GenericContainer<>("ghcr.io/navikt/mock-oauth2-server:8")
          .withEnv("JSON_CONFIG", "{\"interactiveLogin\": true}")
          .withExposedPorts(8080)
          .waitingFor(Wait.forHttp("/isalive"));

  static {
    SERVER.start();
  }

  private GoogleStandIn() {}

  /** It plays any number of companies, each with keys of its own. */
  public static String of(String company) {
    return "http://localhost:" + SERVER.getFirstMappedPort() + "/" + company;
  }

  /**
   * Somebody with this number signs in on the page, and Google says this about them.
   *
   * @return where Google sends their browser
   */
  public static URI signIn(String page, String subject, Map<String, ?> claims) {
    String form = "username=" + encode(subject) + "&claims=" + encode(JSON.writeValueAsString(claims));
    var request =
        HttpRequest.newBuilder(URI.create(page))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form))
            .build();
    try {
      var answer = CLIENT.send(request, BodyHandlers.ofString());
      return URI.create(answer.headers().firstValue("Location").orElseThrow());
    } catch (Exception e) {
      throw new AssertionError("the stand-in for Google did not answer", e);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
