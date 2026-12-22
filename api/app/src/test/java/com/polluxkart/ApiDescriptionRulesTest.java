package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Describes two made-up addresses and reads the result as the website's generator would. */
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
@Import({ApiDescription.class, ApiDescriptionRulesTest.OrderController.class})
class ApiDescriptionRulesTest {

  @Autowired private OpenApiWebMvcResource springdoc;
  private JsonNode api;

  @BeforeEach
  void describe() throws Exception {
    api = JsonMapper.shared().readTree(ApiDescription.of(springdoc));
  }

  @Test
  void aFieldIsAlwaysThereUnlessTheCodeSaysItMayBeEmpty() {
    JsonNode order = type("OrderView");

    assertThat(textsIn(order.path("required")))
        .containsExactlyInAnyOrder("id", "totalPaise", "lines", "state");
    assertThat(textsIn(property(order, "note").path("type"))).containsExactly("string", "null");
    assertThat(property(order, "deliverTo").path("anyOf").toString())
        .isEqualTo(
            "[{\"$ref\":\"#/components/schemas/OrderAddress\"},{\"type\":\"null\"}]");
    assertThat(property(order, "cancelledBy").path("enum").toString())
        .isEqualTo("[\"SHOPPER\",\"STORE\",null]");
    assertThat(property(order, "state").path("type").asString()).isEqualTo("string");
    assertThat(textsIn(type("OrderPlace").path("required"))).containsExactly("name");
  }

  @Test
  void everyAddressSaysWhoAnswersAndWhatItCanAnswer() {
    JsonNode order = api.path("paths").path("/api/v1/test/orders/{id}").path("get");
    assertThat(order.path("operationId").asString()).isEqualTo("readOrder");
    assertThat(order.path("responses").propertyNames()).containsExactlyInAnyOrder("200", "default");
    assertThat(answer(order, "200", "application/json")).endsWith("/OrderView");

    JsonNode place = api.path("paths").path("/api/v1/test/orders").path("post");
    assertThat(place.path("responses").propertyNames())
        .containsExactlyInAnyOrder("201", "default");
    assertThat(place.has("parameters")).as("what Spring hands to the method").isFalse();

    JsonNode signOut = api.path("paths").path("/api/v1/auth/logout").path("post");
    assertThat(signOut.path("responses").propertyNames())
        .containsExactlyInAnyOrder("204", "default");
    assertThat(textsIn(order.path("tags"))).containsExactly("app");
    JsonNode register = api.path("paths").path("/api/v1/auth/register").path("post");
    assertThat(textsIn(register.path("tags"))).as("the service").containsExactly("identity");
    for (JsonNode path : api.path("paths")) {
      for (JsonNode operation : path) {
        assertThat(operation.path("operationId").asString()).isNotBlank();
        assertThat(answer(operation, "default", "application/problem+json")).endsWith("/Problem");
      }
    }
  }

  @Test
  void listsEveryCodeTheWebsiteMustExplain() {
    assertThat(textsIn(property(type("Problem"), "code").path("enum")))
        .contains("rate_limited", "csrf_invalid")
        .hasSameSizeAs(ErrorCodes.ofTheShop())
        .containsAll(ErrorCodes.ofTheShop().stream().map(ErrorCode::code).toList());
    assertThat(textsIn(property(type("ProblemField"), "code").path("enum")))
        .contains("required", "invalid", "invalid_length", "invalid_format", "out_of_range");
  }

  @Test
  void saysNothingAboutTheMachineItWasMadeOn() {
    assertThat(api.propertyNames())
        .containsExactlyInAnyOrder("openapi", "info", "paths", "components");
    assertThat(api.path("paths").propertyNames()).allMatch(path -> path.startsWith("/api/v1/"));
  }

  private JsonNode type(String name) {
    JsonNode type = api.path("components").path("schemas").path(name);
    assertThat(type.isMissingNode()).as(name + " is not described").isFalse();
    return type;
  }

  private static JsonNode property(JsonNode type, String name) {
    return type.path("properties").path(name);
  }

  private static String answer(JsonNode operation, String status, String mediaType) {
    return operation
        .path("responses")
        .path(status)
        .path("content")
        .path(mediaType)
        .path("schema")
        .path("$ref")
        .asString();
  }

  private static List<String> textsIn(JsonNode list) {
    return list.valueStream().map(JsonNode::asString).toList();
  }

  @RestController
  static class OrderController {

    @GetMapping("/api/v1/test/orders/{id}")
    View readOrder(@PathVariable UUID id) {
      throw new UnsupportedOperationException();
    }

    @PostMapping("/api/v1/test/orders")
    @ResponseStatus(HttpStatus.CREATED)
    View placeTestOrder(@RequestBody @Valid Place order, CsrfToken token) {
      throw new UnsupportedOperationException();
    }

    record View(
        UUID id,
        long totalPaise,
        List<Address> lines,
        Who state,
        @Nullable String note,
        @Nullable Address deliverTo,
        @Nullable Who cancelledBy) {}

    record Address(String line) {}

    record Place(@NotBlank String name, @Nullable Integer count) {}

    enum Who {
      SHOPPER,
      STORE
    }
  }
}
