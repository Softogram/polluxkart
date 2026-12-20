package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

/** One id ties together an answer, its error body, and every log line written on its behalf. */
@IntegrationTest
@Import({RequestIdTest.Shop.class, RequestIdTest.Filters.class})
@ExtendWith(OutputCaptureExtension.class)
class RequestIdTest {

  private static final Logger LOG = LoggerFactory.getLogger(RequestIdTest.class);

  @LocalServerPort private int port;
  @Autowired private TaskDecorator keepLogFields;

  @AfterEach
  void leaveNothingBehind() {
    MDC.clear();
  }

  @ParameterizedTest
  @CsvSource({
    "works,         200, ",
    "nowhere,       404, request_refused",
    "bug,           500, request_failed",
    "filter-bug,    500, request_failed",
    "filter-refuses,403, request_refused"
  })
  void everyAnswerCarriesTheIdOfItsLogLines(
      String path, int status, String event, CapturedOutput output) {
    var answer = get("/api/v1/test-id/" + path, null);
    String id = answer.getResponseHeaders().getFirst("X-Request-Id");

    assertThat(answer.getStatus().value()).isEqualTo(status);
    assertThat(UUID.fromString(id)).isNotNull();
    var lines = Logs.ofRequest(output, id);
    assertThat(lines).hasSize(1);
    if (event != null) {
      assertThat(new String(answer.getResponseBodyContent()))
          .contains("\"requestId\":\"" + id + "\"");
      assertThat(lines.getFirst().path("event").asString()).isEqualTo(event);
    }
  }

  @Test
  void aReferenceNumberLeadsToWhatHappenedAndNotToWhoItWas(CapturedOutput output) {
    get("/api/v1/test-id/order/priya@example.com?phone=9876543210", "reference-1");

    var line = Logs.ofRequest(output, "reference-1").getFirst();
    assertThat(line.path("level").asString()).isEqualTo("INFO");
    assertThat(line.path("code").asString()).isEqualTo("validation_failed");
    assertThat(line.path("method").asString()).isEqualTo("GET");
    assertThat(line.path("route").asString()).isEqualTo("/api/v1/test-id/order/{id}");
    Logs.assertNeverMention(output, "priya@example.com", "9876543210");
  }

  @Test
  void aSafeIdFromTheCallerIsKept() {
    var answer = get("/api/v1/test-id/works", "0192f7c4-2b1e-7a3d");

    assertThat(answer.getResponseHeaders().get("X-Request-Id"))
        .containsExactly("0192f7c4-2b1e-7a3d");
  }

  /** Called directly, because an HTTP client refuses to send a line break. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "short-1",
        "12345678901234567890123456789012345678901234567890123456789012345",
        "with space",
        "reference-1\n",
        "reference-1\r\n{\"level\":\"ERROR\"}",
        "\"quoted-1\"",
        "caf\u00e9-caf\u00e9"
      })
  void anyOtherIdIsReplaced(String unsafe) throws Exception {
    var request = new MockHttpServletRequest();
    request.addHeader("X-Request-Id", unsafe);
    var response = new MockHttpServletResponse();
    var during = new AtomicReference<String>();

    new RequestIdFilter()
        .doFilter(request, response, (in, out) -> during.set(MDC.get("requestId")));

    assertThat(UUID.fromString(during.get())).isNotNull();
    assertThat(response.getHeaders("X-Request-Id")).containsExactly(during.get());
  }

  /** Servers reuse threads, and the next request must not be logged under this one's id. */
  @Test
  void theIdIsGoneFromTheThreadAfterwards() throws Exception {
    new RequestIdFilter()
        .doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), (in, out) -> {});
    assertThat(MDC.get("requestId")).isNull();

    assertThatThrownBy(
            () ->
                new RequestIdFilter()
                    .doFilter(
                        new MockHttpServletRequest(),
                        new MockHttpServletResponse(),
                        (in, out) -> {
                          throw new ServletException("broken");
                        }))
        .hasMessage("broken");
    assertThat(MDC.get("requestId")).isNull();
  }

  @Test
  void workHandedToAnotherThreadIsLoggedUnderTheSameId(CapturedOutput output) {
    get("/api/v1/test-id/background", "reference-2");

    assertThat(Logs.ofRequest(output, "reference-2"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("message").asString()).isEqualTo("in background"));
  }

  @Test
  void theOtherThreadGetsBackWhatItHadBefore() {
    MDC.put("requestId", "reference-3");
    var seen = new AtomicReference<String>();
    Runnable work = keepLogFields.decorate(() -> seen.set(MDC.get("requestId")));

    MDC.put("requestId", "reference-4");
    work.run();
    assertThat(seen).hasValue("reference-3");
    assertThat(MDC.get("requestId")).isEqualTo("reference-4");

    MDC.clear();
    work.run();
    assertThat(MDC.get("requestId")).isNull();
  }

  private EntityExchangeResult<byte[]> get(String path, String requestId) {
    var client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    var request = client.get().uri(path);
    if (requestId != null) {
      request = request.header("X-Request-Id", requestId);
    }
    return request.exchange().expectBody().returnResult();
  }

  @RestController
  static class Shop {
    private final AsyncTaskExecutor background;

    Shop(AsyncTaskExecutor background) {
      this.background = background;
    }

    @GetMapping("/api/v1/test-id/works")
    void works() {
      LOG.info("works");
    }

    @GetMapping("/api/v1/test-id/bug")
    void bug() {
      throw new IllegalStateException("a bug");
    }

    @GetMapping("/api/v1/test-id/order/{id}")
    void order(@PathVariable UUID id) {}

    @GetMapping("/api/v1/test-id/background")
    void background() throws Exception {
      background.submit(() -> LOG.info("in background")).get();
    }
  }

  @Component
  static class Filters extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
      switch (request.getRequestURI()) {
        case "/api/v1/test-id/filter-bug" -> throw new IllegalStateException("a bug");
        case "/api/v1/test-id/filter-refuses" -> response.sendError(403);
        default -> chain.doFilter(request, response);
      }
    }
  }
}
