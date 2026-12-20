package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A check that never fails would hide every leak, so it is checked itself. */
class LogsTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "welcome priya+shop@example.com",
        "welcome PRIYA+shop@Example.com",
        "GET /verify?email=priya%2Bshop%40example.com"
      })
  void findsAPersonalValueInAnyForm(String logged) {
    assertThatThrownBy(() -> Logs.assertNeverMention(logged, "priya+shop@example.com"))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  void findsAValueThatJsonWritesDifferently() {
    assertThatThrownBy(
            () -> Logs.assertNeverMention("{\"to\":\"12 \\\"Rose\\\" Lane\"}", "12 \"Rose\" Lane"))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  void acceptsOrdinaryLines() {
    assertThatCode(
            () -> Logs.assertNeverMention("{\"event\":\"order_placed\"}", "priya@example.com"))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest
  @ValueSource(strings = {"Started in 2 seconds", "{\"level\":\"INFO\"", "\tat com.polluxkart.Shop"})
  void refusesALineThatIsNotJson(String line) {
    assertThatThrownBy(() -> Logs.readAll("{\"level\":\"INFO\"}\n" + line))
        .isInstanceOf(Throwable.class);
  }
}
