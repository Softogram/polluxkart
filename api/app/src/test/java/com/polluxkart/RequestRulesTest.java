package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/** What every request must pass before a controller sees it, tried from outside as a browser would. */
@IntegrationTest
@Import(RequestRulesTest.Shop.class)
@ExtendWith(OutputCaptureExtension.class)
class RequestRulesTest {

  private static final int LIMIT = 128 * 1024;
  private static final String COOKIE = "__Host-XSRF-TOKEN";

  /** Everything a stranger may call. An address that is missing here and not refused fails the build. */
  private static final Set<String> PUBLIC =
      Set.of(
          "GET /api/v1/health",
          "GET /api/v1/csrf",
          "GET /api/v1/auth/google/start",
          "GET /api/v1/auth/google/callback",
          "POST /api/v1/auth/register",
          "POST /api/v1/auth/verify-email",
          "POST /api/v1/auth/password-reset/request",
          "POST /api/v1/auth/password-reset/confirm",
          "POST /api/v1/auth/login",
          "POST /api/v1/auth/logout",
          "POST /api/v1/webhooks/test");

  @LocalServerPort private int port;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping routes;

  @Value("${server.tomcat.remoteip.internal-proxies}")
  private String proxies;

  private final HttpClient client = HttpClient.newHttpClient();

  @ParameterizedTest
  @CsvSource({
    "GET,  /api/v1/health,           0,      200",
    "GET,  /api/v1/orders,           0,      401",
    "POST, /api/v1/orders,           2,      403",
    "POST, /api/v1/webhooks/nowhere, 2,      404",
    "POST, /api/v1/orders,           131073, 413",
    "GET,  /api/v1/health;x=1,       0,      400"
  })
  void everyAnswerHasTheSameHeaders(String method, String path, int size, int status)
      throws Exception {
    var answer = send(method, path, BodyPublishers.ofByteArray(new byte[size]));

    assertThat(answer.statusCode()).isEqualTo(status);
    assertThat(answer.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
    assertThat(answer.headers().allValues("Referrer-Policy"))
        .containsExactly("strict-origin-when-cross-origin");
    assertThat(answer.headers().allValues("Content-Security-Policy"))
        .containsExactly("default-src 'none'; frame-ancestors 'none'");
    assertThat(answer.headers().allValues("Cache-Control"))
        .singleElement()
        .asString()
        .contains("no-store");
    assertThat(answer.headers().allValues("X-Request-Id")).hasSize(1);
    assertThat(answer.headers().map().keySet())
        .doesNotContain("server", "x-powered-by", "strict-transport-security")
        .noneMatch(name -> name.startsWith("access-control-"));
    // Only a change refused for its token brings a new one, so that the website can try again.
    assertThat(answer.headers().firstValue("Set-Cookie").isPresent()).isEqualTo(status == 403);
    if (status >= 400) {
      assertThat(answer.body()).startsWith("{\"type\":\"https://polluxkart.com/problems/");
    }
  }

  @Test
  void anEndpointMayAllowItsAnswerToBeKept() throws Exception {
    var answer = send("GET", "/api/v1/test/cacheable", BodyPublishers.noBody());

    assertThat(answer.headers().allValues("Cache-Control")).containsExactly("max-age=60");
    assertThat(answer.headers().firstValue("Pragma")).isEmpty();
  }

  /** Our proxy handles HTTPS and says so, and the browser is then told to keep using it. */
  @Test
  void aBrowserThatCameByHttpsIsToldToStayThere() throws Exception {
    var answer =
        send("GET", "/api/v1/health", BodyPublishers.noBody(), "X-Forwarded-Proto", "https");

    assertThat(answer.headers().allValues("Strict-Transport-Security"))
        .containsExactly("max-age=2592000");
  }

  @Test
  void theTokenCookieCanBeReadByOurPagesAndSetByNobodyElse() throws Exception {
    var answer = send("GET", "/api/v1/csrf", BodyPublishers.noBody());

    assertThat(answer.headers().allValues("Set-Cookie"))
        .singleElement()
        .asString()
        .startsWith(COOKIE + "=" + tokenIn(answer) + ";")
        .contains("; Path=/", "; Secure", "; SameSite=Lax")
        .doesNotContain("HttpOnly", "Domain");
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void aChangeNeedsTheTokenInBothPlaces(String method) throws Exception {
    String token = token();
    String cookie = COOKIE + "=" + token;

    // Past this check, the next one asks who is calling.
    assertCode(change(method, "Cookie", cookie, "X-XSRF-TOKEN", token), 401, "unauthenticated");
    assertCode(change(method), 403, "csrf_invalid");
    assertCode(change(method, "Cookie", cookie), 403, "csrf_invalid");
    assertCode(change(method, "X-XSRF-TOKEN", token), 403, "csrf_invalid");
    assertCode(change(method, "Cookie", cookie, "X-XSRF-TOKEN", token()), 403, "csrf_invalid");
  }

  @ParameterizedTest
  @CsvSource({
    "/api/v1/webhooks/test, 200",
    "/api/v1/webhooksx,     403",
    "/api/v1/webhook,       403",
    "/webhooks/test,        403"
  })
  void onlyWebhooksNeedNoToken(String path, int status) throws Exception {
    assertThat(send("POST", path, BodyPublishers.ofString("{}")).statusCode()).isEqualTo(status);
  }

  /** Reads the real list of addresses, so one that is added later is covered without anyone's help. */
  @Test
  void aStrangerGetsNowhereExceptWhereWeSay() throws Exception {
    String token = token();
    var open = new ArrayList<String>();
    int admin = 0;
    for (var mapping : routes.getHandlerMethods().keySet()) {
      Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
      for (String pattern : mapping.getPatternValues()) {
        String method = methods.isEmpty() ? "GET" : methods.iterator().next().name();
        if (pattern.startsWith("/api/v1/test/")) {
          continue;
        }
        var answer =
            send(
                method,
                pattern.replaceAll("\\{[^}]+}", "1"),
                BodyPublishers.ofString("{}"),
                "Cookie",
                COOKIE + "=" + token,
                "X-XSRF-TOKEN",
                token);
        admin += pattern.startsWith("/api/v1/admin/") ? 1 : 0;
        if (answer.statusCode() != 401) {
          open.add(method + " " + pattern);
        }
      }
    }

    assertThat(open).containsExactlyInAnyOrderElementsOf(PUBLIC);
    assertThat(admin).as("admin addresses tried").isPositive();
  }

  /** A rule inside a controller is refused like one in front of it, and is not a bug of ours. */
  @Test
  void aRefusalInsideAControllerLooksTheSame() throws Exception {
    assertCode(
        send("POST", "/api/v1/webhooks/refused-inside", BodyPublishers.noBody()),
        401,
        "unauthenticated");
  }

  @Test
  void aBodyOfExactlyTheLimitArrivesWhole() throws Exception {
    var full = new byte[LIMIT];

    assertThat(send("POST", "/api/v1/webhooks/test", BodyPublishers.ofByteArray(full)).body())
        .isEqualTo(String.valueOf(LIMIT));
    assertThat(send("POST", "/api/v1/webhooks/test", withoutLength(full)).body())
        .isEqualTo(String.valueOf(LIMIT));
  }

  /** The second one does not say in advance how long it is. */
  @Test
  void oneByteMoreIsRefusedBeforeTheController() throws Exception {
    var tooMuch = new byte[LIMIT + 1];
    int before = Shop.received;

    assertCode(
        send("POST", "/api/v1/webhooks/test", BodyPublishers.ofByteArray(tooMuch)),
        413,
        "payload_too_large");
    assertCode(
        send("POST", "/api/v1/webhooks/test", withoutLength(tooMuch)), 413, "payload_too_large");
    assertThat(Shop.received).isEqualTo(before);
  }

  /** There is no arrangement with any other website, so none may read our answers. */
  @ParameterizedTest
  @ValueSource(strings = {"GET", "OPTIONS"})
  void anotherWebsiteIsNeverGivenPermission(String method) throws Exception {
    var answer =
        send(
            method,
            "/api/v1/health",
            BodyPublishers.noBody(),
            "Origin",
            "https://evil.example",
            "Access-Control-Request-Method",
            "GET");

    assertThat(answer.headers().map().keySet())
        .noneMatch(name -> name.startsWith("access-control-"));
  }

  @Test
  void ourProxyTellsUsWhoIsCalling() throws Exception {
    var answer =
        send(
            "GET",
            "/api/v1/test/caller",
            BodyPublishers.noBody(),
            "X-Forwarded-For",
            "203.0.113.7",
            "X-Forwarded-Proto",
            "https");

    assertThat(answer.body()).isEqualTo("203.0.113.7 secure");
  }

  /** A caller may put any address in front, and ours is the last one that is believed. */
  @Test
  void anAddressTheCallerMadeUpIsNotBelieved() throws Exception {
    var answer =
        send(
            "GET",
            "/api/v1/test/caller",
            BodyPublishers.noBody(),
            "X-Forwarded-For",
            "198.51.100.1, 203.0.113.7, 172.18.0.2");

    assertThat(answer.body()).isEqualTo("203.0.113.7 plain");
  }

  @ParameterizedTest
  @CsvSource({
    "127.0.0.1,       true",
    "172.16.0.1,      true",
    "172.31.255.254,  true",
    "172.15.0.1,      false",
    "172.32.0.1,      false",
    "10.0.0.5,        false",
    "192.168.1.5,     false",
    "203.0.113.7,     false"
  })
  void onlyOurOwnProxyIsBelieved(String address, boolean believed) {
    assertThat(address.matches(proxies)).isEqualTo(believed);
  }

  /** The caller leaves in the middle, after announcing a length or none. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Transfer-Encoding: chunked\r\n\r\nFF\r\nonly a little",
        "Content-Length: 255\r\n\r\nonly a little"
      })
  void aCallerWhoBreaksOffIsNotAFailureOfOurs(String lengthAndBody, CapturedOutput output)
      throws Exception {
    try (var socket = new Socket("127.0.0.1", port)) {
      socket
          .getOutputStream()
          .write(
              ("POST /api/v1/webhooks/test HTTP/1.1\r\nHost: shop\r\nX-Request-Id: broke-off-1\r\n"
                      + lengthAndBody)
                  .getBytes());
    }

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                assertThat(Logs.ofRequest(output, "broke-off-1"))
                    .singleElement()
                    .satisfies(
                        line -> {
                          assertThat(line.path("level").asString()).isEqualTo("INFO");
                          assertThat(line.path("code").asString()).isEqualTo("malformed_body");
                        }));
  }

  @Test
  void anAddressOurServerCannotReadIsRefusedInOurShape() throws Exception {
    try (var socket = new Socket("127.0.0.1", port)) {
      socket
          .getOutputStream()
          .write("GET /api/v1//health HTTP/1.1\r\nHost: shop\r\nConnection: close\r\n\r\n".getBytes());

      assertThat(new String(socket.getInputStream().readAllBytes()))
          .startsWith("HTTP/1.1 400")
          .contains("/problems/validation_failed");
    }
  }

  private String token() throws Exception {
    return tokenIn(send("GET", "/api/v1/csrf", BodyPublishers.noBody()));
  }

  /** From the answer itself, as the website reads it. */
  private static String tokenIn(HttpResponse<String> answer) {
    return new JsonMapper().readTree(answer.body()).required("token").asString();
  }

  private HttpResponse<String> change(String method, String... headers) throws Exception {
    return send(method, "/api/v1/orders", BodyPublishers.ofString("{}"), headers);
  }

  private static BodyPublisher withoutLength(byte[] body) {
    return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body));
  }

  private static void assertCode(HttpResponse<String> answer, int status, String code) {
    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(status);
    assertThat(answer.body()).contains("\"code\":\"" + code + "\"");
  }

  private HttpResponse<String> send(
      String method, String path, BodyPublisher body, String... headers)
      throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(10))
            .method(method, body);
    for (int i = 0; i < headers.length; i += 2) {
      request.header(headers[i], headers[i + 1]);
    }
    return client.send(request.build(), BodyHandlers.ofString());
  }

  @RestController
  static class Shop {
    static volatile int received;

    @PostMapping("/api/v1/webhooks/test")
    int webhook(@RequestBody byte[] body) {
      received++;
      return body.length;
    }

    /** Nobody listed this one as public. */
    @GetMapping("/api/v1/forgotten")
    void forgotten() {}

    /** Outside /api, where nothing should be, and still not open. */
    @GetMapping("/misplaced")
    void misplaced() {}

    @GetMapping("/api/v1/admin/test/{id}")
    void admin() {}

    @PostMapping("/api/v1/webhooks/refused-inside")
    void refusedInside() {
      throw new AccessDeniedException("not yours");
    }

    @GetMapping("/api/v1/test/cacheable")
    ResponseEntity<Map<String, String>> cacheable() {
      return ResponseEntity.ok()
          .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)))
          .body(Map.of());
    }

    @GetMapping("/api/v1/test/caller")
    String caller(HttpServletRequest request) {
      return request.getRemoteAddr() + (request.isSecure() ? " secure" : " plain");
    }
  }
}
