package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Two services that use one name would share one description, and it would be wrong for one of them. */
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
@Import({
  ApiDescription.class,
  ApiDescriptionClashTest.Orders.CartController.class,
  ApiDescriptionClashTest.Carts.CartController.class
})
class ApiDescriptionClashTest {

  @Autowired private OpenApiWebMvcResource springdoc;

  @Test
  void twoTypesOrTwoAddressesMayNotShareAName() {
    assertThatThrownBy(() -> ApiDescription.of(springdoc))
        .hasMessageContaining("GET /api/v1/test/")
        .hasMessageContaining("are both readCart")
        .hasMessageContaining("Orders$CartController$View")
        .hasMessageContaining("are both CartView");
  }

  static class Orders {
    @RestController("orders")
    static class CartController {
      @GetMapping("/api/v1/test/orders")
      View readCart() {
        throw new UnsupportedOperationException();
      }

      record View(String order) {}
    }
  }

  static class Carts {
    @RestController("carts")
    static class CartController {
      @GetMapping("/api/v1/test/carts")
      View readCart() {
        throw new UnsupportedOperationException();
      }

      record View(String cart) {}
    }
  }
}
