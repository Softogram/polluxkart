package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EmailAddressTest {

  private static final String LONGEST_DOMAIN = ("b".repeat(61) + ".").repeat(3) + "in";

  @ParameterizedTest
  @ValueSource(
      strings = {"priya@example.com", "Priya.Sharma+shop@mail.example.co.in", "o'neil_7@a-b.in"})
  void acceptsWhatPeopleHave(String value) {
    assertThat(new EmailAddress(value).value()).isEqualTo(value);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        " ",
        "priya",
        "priya@",
        "@example.com",
        "priya@example",
        "priya@example.",
        "priya@.com",
        "priya@@example.com",
        " priya@example.com",
        "priya @example.com",
        "Priya <priya@example.com>",
        "priya@example.com,other@example.com",
        "priya@example.com\nBcc: other@example.com",
        "प्रिया@example.com"
      })
  void refusesTheRestAndDoesNotRepeatIt(String value) {
    assertThat(EmailAddress.isValid(value)).isFalse();
    assertThatThrownBy(() -> new EmailAddress(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("not an email address");
  }

  @Test
  void isAtMost254LettersLong() {
    String longest = "a".repeat(64) + "@" + "b".repeat(1) + LONGEST_DOMAIN;
    assertThat(longest).hasSize(254);

    assertThat(EmailAddress.isValid(longest)).isTrue();
    assertThat(EmailAddress.isValid(longest + "c")).isFalse();
  }

  @Test
  void printsAMask() {
    assertThat(new EmailAddress("priya@example.com")).hasToString("[email address]");
  }
}
