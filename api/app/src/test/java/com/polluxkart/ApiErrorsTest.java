package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shared.ServiceException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.net.Socket;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Every error a client can meet has one shape and gives nothing away about the code behind it. */
@IntegrationTest
@Import({ApiErrorsTest.Shop.class, ApiErrorsTest.Filters.class})
@ExtendWith(OutputCaptureExtension.class)
class ApiErrorsTest {

  private static final String LEAK = "SELECT secret FROM com.polluxkart.Internal";

  @LocalServerPort private int port;
  private RestTestClient client;

  @BeforeEach
  void connect() {
    client =
        RestTestClient.bindToServer()
            .baseUrl("http://127.0.0.1:" + port)
            .defaultHeader("X-Request-Id", "request-1")
            .build();
  }

  @ParameterizedTest
  @CsvSource({
    "/api/v1/test/nowhere,            404, not_found",
    "/api/v1/nowhere,                 401, unauthenticated",
    "/error,                          401, unauthenticated",
    "/api/v1/test/order/not-a-uuid,   400, validation_failed",
    "/api/v1/test/price-changed,      409, price_changed",
    "/api/v1/test/changed-meanwhile,  409, concurrent_update",
    "/api/v1/test/too-big,            413, payload_too_large",
    "/api/v1/test/database-down,      503, service_unavailable",
    "/api/v1/test/supplier-down,      503, supplier_unavailable",
    "/api/v1/test/bug,                500, internal_error",
    "/api/v1/test/filter-bug,         500, internal_error",
    "/api/v1/test/filter-refuses,     403, forbidden",
    "/api/v1/test/filter-teapot,      400, validation_failed"
  })
  void everyFailureHasACodeAndTheSameShape(String path, int status, String code) {
    var response = get(path);

    assertThat(response.getStatus().value()).isEqualTo(status);
    assertProblem(response, status, code);
  }

  @Test
  void theWholeBodyIsExactlyThis() {
    assertThat(body(get("/api/v1/test/price-changed")))
        .isEqualTo(
            """
            {"type":"%s/problems/price_changed",\
            "title":"Prices changed since your quote","status":409,"code":"price_changed",\
            "requestId":"request-1"}""".formatted(OurShop.ADDRESS));
  }

  @Test
  void aWrongMethodSaysWhichOneIsAllowed() {
    var response = post("/api/v1/test/bug", MediaType.APPLICATION_JSON, "{}");

    assertProblem(response, 405, "method_not_allowed");
    assertThat(response.getResponseHeaders().getAllow()).hasToString("[GET]");
  }

  @Test
  void aBodyThatIsNotJsonIsRefused() {
    assertProblem(
        post("/api/v1/test/checkout", MediaType.TEXT_PLAIN, "hello"), 415, "unsupported_media_type");
  }

  @Test
  void aClientThatAcceptsNoJsonStillGetsTheProblem() {
    var response =
        client
            .get()
            .uri("/api/v1/test/json")
            .accept(MediaType.IMAGE_PNG)
            .exchange()
            .expectBody()
            .returnResult();

    assertProblem(response, 406, "not_acceptable");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"{\"email\":", "{\"email\": \"a@b.in\", \"items\": [{\"quantity\": \"many\"}]}"})
  void unreadableJsonIsRefusedWithoutNamingOurClasses(String json) {
    var response = post("/api/v1/test/checkout", MediaType.APPLICATION_JSON, json);

    assertProblem(response, 400, "malformed_body");
    assertThat(body(response)).doesNotContain("errors", "Checkout", "Item");
  }

  @Test
  void everyWrongFieldIsNamedTheWayTheClientSentIt() {
    var response =
        post(
            "/api/v1/test/checkout",
            MediaType.APPLICATION_JSON,
            """
            {"name": " ", "email": "nonsense", "note": "far too long",
             "items": [{"quantity": 2}, {"quantity": 0}]}
            """);

    assertProblem(response, 400, "validation_failed");
    assertThat(body(response))
        .contains("{\"field\":\"name\",\"code\":\"required\"}")
        .contains("{\"field\":\"email\",\"code\":\"invalid_format\"}")
        .contains("{\"field\":\"note\",\"code\":\"invalid_length\"}")
        .contains("{\"field\":\"items[1].quantity\",\"code\":\"out_of_range\"}")
        .doesNotContain("items[0]", "nonsense", "must ");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "/api/v1/test/list              | Idempotency-Key | required",
        "/api/v1/test/list?key=1        | page            | required",
        "/api/v1/test/list?key=1&page=x | page            | invalid",
        "/api/v1/test/list?key=1&page=0 | page            | out_of_range",
        "/api/v1/test/order/not-a-uuid  | id              | invalid"
      })
  void aWrongParameterOrHeaderIsNamedToo(String path, String field, String code) {
    var request = client.get().uri(path);
    if (path.contains("key=1")) {
      request = request.header("Idempotency-Key", "k-1");
    }
    var response = request.exchange().expectBody().returnResult();

    assertProblem(response, 400, "validation_failed");
    assertThat(body(response))
        .contains("\"errors\":[{\"field\":\"%s\",\"code\":\"%s\"}]".formatted(field, code));
  }

  @ParameterizedTest
  @CsvSource({"bug", "filter-bug", "supplier-down", "database-down"})
  void ourOwnFailuresAreLoggedOnceWithTheirCause(String path, CapturedOutput output) {
    var response = get("/api/v1/test/" + path);

    assertThat(body(response)).doesNotContain(LEAK, "Exception", "com.polluxkart", "at ");
    assertThat(Logs.ofRequest(output, "request-1"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("ERROR");
              assertThat(line.path("stack_trace").asString()).contains(LEAK);
            });
  }

  @ParameterizedTest
  @CsvSource({"price-changed", "nowhere", "changed-meanwhile", "order/not-a-uuid"})
  void aRefusalIsOneLineWithoutAStackTrace(String path, CapturedOutput output) {
    get("/api/v1/test/" + path);

    assertThat(Logs.ofRequest(output, "request-1"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("INFO");
              assertThat(line.has("stack_trace")).isFalse();
            });
  }

  @Test
  void nothingIsAddedToAnAnswerThatAlreadyStarted(CapturedOutput output) throws Exception {
    try (var socket = new Socket("127.0.0.1", port)) {
      ask(socket, "breaks-halfway");

      assertThat(new String(socket.getInputStream().readAllBytes()))
          .contains("first half")
          .doesNotContain("problems/");
    }
    assertThat(Logs.ofRequest(output, "request-1"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("level").asString()).isEqualTo("ERROR"));
  }

  @Test
  void aShopperWhoLeavesIsNotAFailureOfOurs(CapturedOutput output) throws Exception {
    // The output so far is the program starting, and the test database with it.
    int before = output.getAll().length();
    try (var socket = new Socket("127.0.0.1", port)) {
      ask(socket, "endless");
      assertThat(socket.getInputStream().read()).isPositive();
    }

    assertThat(Shop.STOPPED.tryAcquire(10, TimeUnit.SECONDS)).isTrue();
    assertThat(output.getAll().substring(before)).doesNotContain("\"ERROR\"", "\"WARN\"");
  }

  private static void ask(Socket socket, String path) throws IOException {
    String request =
        "GET /api/v1/test/%s HTTP/1.1\r\nHost: shop\r\nX-Request-Id: request-1\r\nConnection: close\r\n\r\n";
    socket.getOutputStream().write(request.formatted(path).getBytes());
  }

  private void assertProblem(EntityExchangeResult<byte[]> response, int status, String code) {
    assertThat(response.getStatus().value()).isEqualTo(status);
    assertThat(response.getResponseHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(body(response))
        .startsWith("{\"type\":\"" + OurShop.ADDRESS + "/problems/" + code + "\",\"title\":\"")
        .contains("\"status\":" + status + ",\"code\":\"" + code + "\",\"requestId\":\"request-1\"")
        .doesNotContain("detail", "instance", "timestamp", "trace", LEAK);
  }

  private EntityExchangeResult<byte[]> get(String path) {
    return client.get().uri(path).exchange().expectBody().returnResult();
  }

  private EntityExchangeResult<byte[]> post(String path, MediaType type, String body) {
    return client
        .post()
        .uri(path)
        .header(HttpHeaders.CONTENT_TYPE, type.toString())
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private static String body(EntityExchangeResult<byte[]> response) {
    return new String(response.getResponseBodyContent());
  }

  enum TestErrorCode implements ErrorCode {
    PRICE_CHANGED(
        "price_changed", ErrorCategory.FAILED_PRECONDITION, "Prices changed since your quote"),
    SUPPLIER_UNAVAILABLE(
        "supplier_unavailable", ErrorCategory.UNAVAILABLE, "The supplier does not answer");

    private final String code;
    private final ErrorCategory category;
    private final String title;

    TestErrorCode(String code, ErrorCategory category, String title) {
      this.code = code;
      this.category = category;
      this.title = title;
    }

    @Override
    public String code() {
      return code;
    }

    @Override
    public ErrorCategory category() {
      return category;
    }

    @Override
    public String title() {
      return title;
    }
  }

  record Item(@Min(1) int quantity) {}

  record Checkout(
      @NotBlank String name, @Email String email, @Size(max = 5) String note, List<@Valid Item> items) {}

  @RestController
  static class Shop {
    static final Semaphore STOPPED = new Semaphore(0);

    @GetMapping("/api/v1/test/json")
    Item json() {
      return new Item(1);
    }

    @PostMapping("/api/v1/test/checkout")
    void checkout(@Valid @RequestBody Checkout checkout) {}

    @GetMapping("/api/v1/test/list")
    void list(@RequestHeader("Idempotency-Key") String key, @RequestParam @Min(1) int page) {}

    @GetMapping("/api/v1/test/order/{id}")
    void order(@PathVariable UUID id) {}

    @GetMapping("/api/v1/test/price-changed")
    void priceChanged() {
      throw new ServiceException(TestErrorCode.PRICE_CHANGED, "quote 17 is old");
    }

    @GetMapping("/api/v1/test/supplier-down")
    void supplierDown() {
      throw new ServiceException(
          TestErrorCode.SUPPLIER_UNAVAILABLE, "no answer", new IOException(LEAK));
    }

    @GetMapping("/api/v1/test/changed-meanwhile")
    void changedMeanwhile() {
      throw new OptimisticLockingFailureException(LEAK);
    }

    @GetMapping("/api/v1/test/database-down")
    void databaseDown() {
      throw new CannotGetJdbcConnectionException(LEAK);
    }

    @GetMapping("/api/v1/test/too-big")
    void tooBig() {
      throw new MaxUploadSizeExceededException(1);
    }

    @GetMapping("/api/v1/test/breaks-halfway")
    void breaksHalfway(HttpServletResponse response) throws IOException {
      response.getOutputStream().print("first half");
      response.flushBuffer();
      throw new IllegalStateException(LEAK);
    }

    @GetMapping("/api/v1/test/endless")
    void endless(HttpServletResponse response) throws IOException {
      try {
        while (true) {
          response.getOutputStream().write(new byte[10_000]);
        }
      } finally {
        STOPPED.release();
      }
    }

    @GetMapping("/api/v1/test/bug")
    void bug() {
      throw new IllegalStateException(LEAK);
    }
  }

  /** Stands in for the filters that come later. */
  @Component
  static class Filters extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
      switch (request.getRequestURI()) {
        case "/api/v1/test/filter-bug" -> throw new IllegalStateException(LEAK);
        case "/api/v1/test/filter-refuses" -> response.sendError(403, LEAK);
        case "/api/v1/test/filter-teapot" -> response.sendError(418, LEAK);
        default -> chain.doFilter(request, response);
      }
    }
  }
}
