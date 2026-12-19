package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PolluxKartApplicationTest.ThreadProbe.class)
class PolluxKartApplicationTest {

  @LocalServerPort private int port;

  @Test
  void startsAndServesRequestsOnVirtualThreads() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var request =
          HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/test/virtual")).build();
      var response = client.send(request, HttpResponse.BodyHandlers.ofString());

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.body()).isEqualTo("true");
    }
  }

  @Test
  void doesNotStartWithABrokenBean() {
    var application =
        new SpringApplicationBuilder(PolluxKartApplication.class, BrokenBean.class)
            .web(WebApplicationType.NONE);

    assertThatThrownBy(application::run).hasRootCauseMessage("broken on purpose");
  }

  @RestController
  static class ThreadProbe {
    @GetMapping("/test/virtual")
    boolean virtual() {
      return Thread.currentThread().isVirtual();
    }
  }

  /** Not annotated, because Spring would otherwise load it into the working application too. */
  static class BrokenBean {
    @Bean
    Object broken() {
      throw new IllegalStateException("broken on purpose");
    }
  }
}
