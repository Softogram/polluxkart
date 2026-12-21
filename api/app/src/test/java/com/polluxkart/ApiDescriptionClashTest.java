package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Two services that use one name would share one description, and it would be wrong for one of them. The two
 * made-up services here have names that no real service will take, so that their beans never meet a real one.
 */
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
@Import({
  ApiDescription.class,
  ApiDescriptionClashTest.Kites.SampleController.class,
  ApiDescriptionClashTest.Boats.SampleController.class
})
class ApiDescriptionClashTest {

  @Autowired private OpenApiWebMvcResource springdoc;

  @Test
  void twoTypesOrTwoAddressesMayNotShareAName() {
    assertThatThrownBy(() -> ApiDescription.of(springdoc))
        .hasMessageContaining("GET /api/v1/test/")
        .hasMessageContaining("are both readSample")
        .hasMessageContaining("Kites$SampleController$View")
        .hasMessageContaining("are both SampleView");
  }

  static class Kites {
    @RestController("kitesOfThisTest")
    static class SampleController {
      @GetMapping("/api/v1/test/kites")
      View readSample() {
        throw new UnsupportedOperationException();
      }

      record View(String kite) {}
    }
  }

  static class Boats {
    @RestController("boatsOfThisTest")
    static class SampleController {
      @GetMapping("/api/v1/test/boats")
      View readSample() {
        throw new UnsupportedOperationException();
      }

      record View(String boat) {}
    }
  }
}
