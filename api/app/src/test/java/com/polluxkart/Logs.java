package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads back what the program logged. Every flow that handles personal data has a test that ends with
 * {@link #assertNeverMention}.
 */
final class Logs {

  private static final JsonMapper JSON = new JsonMapper();

  private Logs() {}

  /** Every line, and a failure when one of them is not a JSON object. */
  static List<JsonNode> readAll(String output) {
    return output
        .lines()
        .map(
            line -> {
              assertThat(line).as("a log line").startsWith("{").endsWith("}");
              return JSON.readTree(line);
            })
        .toList();
  }

  /** The lines of one request, which is how somebody looks up a shopper's reference number. */
  static List<JsonNode> ofRequest(CapturedOutput output, String requestId) {
    return readAll(
            output
                .getAll()
                .lines()
                .filter(line -> line.startsWith("{"))
                .reduce("", (all, line) -> all + line + "\n"))
        .stream()
        .filter(line -> line.path("requestId").asString("").equals(requestId))
        .toList();
  }

  /** Also finds a value in other capitals, or encoded the way a web address or JSON encodes it. */
  static void assertNeverMention(CharSequence output, String... personal) {
    String text = output.toString().toLowerCase(Locale.ROOT);
    for (String value : personal) {
      String inJson = JSON.writeValueAsString(value);
      for (String form :
          List.of(
              value,
              URLEncoder.encode(value, StandardCharsets.UTF_8),
              inJson.substring(1, inJson.length() - 1))) {
        assertThat(text).as("the logs").doesNotContain(form.toLowerCase(Locale.ROOT));
      }
    }
  }
}
