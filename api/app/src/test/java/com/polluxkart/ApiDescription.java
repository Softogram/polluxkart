package com.polluxkart;

import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.UserId;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.method.HandlerMethod;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Describes every address of the API, for the website's code to be generated from. springdoc reads the
 * controllers. This class adds what it cannot know. It is a test class, so the shop itself carries none
 * of it and has no page that shows its addresses.
 */
@TestConfiguration(proxyBeanMethods = false)
class ApiDescription {

  static {
    // Spring hands these to a controller. No client sends them.
    SpringDocUtils.getConfig()
        .addRequestWrapperToIgnore(CsrfToken.class)
        .addSimpleTypesForParameterObject(UserId.class);
  }

  /** Sorted, so that a change in the file is always a change in the API. */
  static String of(OpenApiWebMvcResource springdoc) throws Exception {
    byte[] json = springdoc.openapiJson(new MockHttpServletRequest(), "", Locale.ENGLISH);
    var sorted =
        JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();
    Map<?, ?> api = sorted.readValue(json, Map.class);
    // The address of this test server.
    api.remove("servers");
    return sorted.writeValueAsString(api) + "\n";
  }

  @Bean
  OperationCustomizer operations() {
    return (operation, method) -> {
      operation.setOperationId(method.getMethod().getName());
      operation.setTags(List.of(serviceOf(method)));
      operation
          .getResponses()
          .addApiResponse(
              "default",
              new ApiResponse().description("Every error").content(content("problem+json", "Problem")));
      if (method.getBeanType() == HealthController.class) {
        operation
            .getResponses()
            .addApiResponse(
                String.valueOf(HttpStatus.SERVICE_UNAVAILABLE.value()),
                new ApiResponse().description("Down").content(content("json", "HealthAnswer")));
      }
      return operation;
    };
  }

  /** {@code com.polluxkart.order.internal.web} is the order service, and the root is the program. */
  private static String serviceOf(HandlerMethod method) {
    String[] names = method.getBeanType().getPackageName().split("\\.");
    return names.length > 2 ? names[2] : "app";
  }

  @Bean
  OpenApiCustomizer wholeFile(Types types) {
    return api -> {
      api.info(new Info().title("PolluxKart API").version("v1"));
      // Every error has this body, and no controller returns it, so springdoc never meets it.
      ModelConverters.getInstance(true)
          .readAll(new AnnotatedType(Problem.class))
          .forEach(api.getComponents()::addSchemas);
      listTheCodes(api.getComponents().getSchemas().get("Problem"));
      var clashes = new ArrayList<>(types.clashes);
      clashes.addAll(addressesWithOneName(api));
      if (!clashes.isEmpty()) {
        throw new IllegalStateException("rename one of each two: " + String.join(", ", clashes));
      }
    };
  }

  @SuppressWarnings("unchecked")
  private static void listTheCodes(Schema<?> problem) {
    var code = (Schema<String>) problem.getProperties().get("code");
    code.setEnum(ErrorCodes.ofTheShop().stream().map(ErrorCode::code).sorted().toList());
  }

  private static List<String> addressesWithOneName(OpenAPI api) {
    var seen = new HashMap<String, String>();
    var clashes = new ArrayList<String>();
    api.getPaths()
        .forEach(
            (path, item) ->
                item.readOperationsMap()
                    .forEach(
                        (verb, operation) -> {
                          String here = verb + " " + path;
                          String other = seen.put(operation.getOperationId(), here);
                          if (other != null) {
                            clashes.add(
                                "%s and %s are both %s"
                                    .formatted(other, here, operation.getOperationId()));
                          }
                        }));
    return clashes;
  }

  private static Content content(String json, String type) {
    return new Content()
        .addMediaType(
            "application/" + json,
            new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + type)));
  }

  @Bean
  Types types() {
    return new Types();
  }

  /** Names our records, and says which of their fields are always there. */
  static class Types implements ModelConverter {
    private final Map<String, JavaType> named = new HashMap<>();
    // Kept for later, because springdoc catches what is thrown here and goes on.
    private final Set<String> clashes = new TreeSet<>();

    @Override
    public Schema<?> resolve(
        AnnotatedType annotated, ModelConverterContext context, Iterator<ModelConverter> chain) {
      JavaType type = Json.mapper().constructType(annotated.getType());
      if (type == null || !type.getRawClass().isRecord()) {
        return chain.hasNext() ? chain.next().resolve(annotated, context, chain) : null;
      }
      String name = nameOf(type);
      JavaType other = named.put(name, type);
      if (other != null && !other.equals(type)) {
        clashes.add("%s and %s are both %s".formatted(other.toCanonical(), type.toCanonical(), name));
      }
      Schema<?> schema = chain.next().resolve(annotated.name(name), context, chain);
      Schema<?> described = context.getDefinedModels().get(name);
      if (described != null) {
        for (RecordComponent field : type.getRawClass().getRecordComponents()) {
          describe(field, described);
        }
      }
      return schema;
    }

    /** {@code HealthController.Answer} becomes HealthAnswer, because every service may have an Answer. */
    private static String nameOf(JavaType type) {
      var name = new StringBuilder(type.getRawClass().getSimpleName());
      Class<?> outer = type.getRawClass().getEnclosingClass();
      if (outer != null) {
        name.insert(0, outer.getSimpleName().replaceFirst("Controller$", ""));
      }
      type.getBindings().getTypeParameters().forEach(inner -> name.append(nameOf(inner)));
      return name.toString();
    }

    private static void describe(RecordComponent field, Schema<?> record) {
      Schema<?> value = record.getProperties().get(field.getName());
      if (!field.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
        if (record.getRequired() == null || !record.getRequired().contains(field.getName())) {
          record.addRequiredItem(field.getName());
        }
      } else if (value.get$ref() != null) {
        var none = new Schema<>();
        none.addType("null");
        var either = new Schema<>();
        either.setAnyOf(List.of(value, none));
        record.addProperty(field.getName(), either);
      } else {
        value.addType("null");
        if (value.getEnum() != null) {
          value.addEnumItemObject(null);
        }
      }
    }
  }
}
