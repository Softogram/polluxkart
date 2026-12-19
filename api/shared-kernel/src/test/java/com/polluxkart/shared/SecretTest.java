package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SecretTest {

  private record Settings(String user, Secret password) {}

  @Test
  void isOnlyReadOnPurpose() {
    assertThat(new Secret("hunter2").reveal()).isEqualTo("hunter2");
  }

  @Test
  void printsAMaskOnItsOwnAndInsideARecord() {
    var settings = new Settings("shop", new Secret("hunter2"));

    assertThat(settings.password()).hasToString("[secret]");
    assertThat(settings).hasToString("Settings[user=shop, password=[secret]]");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   "})
  void cannotBeBlank(String value) {
    assertThatThrownBy(() -> new Secret(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("a secret cannot be blank");
  }
}
