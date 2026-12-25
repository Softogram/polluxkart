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
public final class Logs {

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
    return with(output, "requestId", requestId);
  }

  /**
   * What the job itself wrote. An event that it publishes takes the job's name along to its listener, which runs on a
   * thread of its own and writes whenever it comes to that, also after the job has ended.
   */
  static List<JsonNode> ofJob(CapturedOutput output, String job) {
    return with(output, "job", job).stream()
        .filter(line -> !ListenerThreads.isOne(line.path("thread_name").asString("")))
        .toList();
  }

  public static List<JsonNode> withEvent(CapturedOutput output, String event) {
    return with(output, "event", event);
  }

  private static List<JsonNode> with(CapturedOutput output, String field, String value) {
    return output
        .getAll()
        .lines()
        // Before the program starts, the test tools write lines of their own.
        .filter(line -> line.startsWith("{"))
        .map(JSON::readTree)
        .filter(line -> line.path(field).asString("").equals(value))
        .toList();
  }

  /** Also finds a value in other capitals, or encoded the way a web address or JSON encodes it. */
  public static void assertNeverMention(CharSequence output, String... personal) {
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
