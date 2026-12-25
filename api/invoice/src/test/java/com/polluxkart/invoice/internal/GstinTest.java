package com.polluxkart.invoice.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.IndianState;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every number here is made up: no PAN has the digits 0000. Their check characters come from another program than ours. */
class GstinTest {

  private static final String OURS = "09AAAAA0000A1Z0";
  private static final String SIGNS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

  @ParameterizedTest
  @CsvSource({
    "09AAAAA0000A1Z, 0",
    "09AAAAA0000A2Z, Z",
    "09BBBBB0000B1Z, R",
    "29AAAAA0000A1Z, Y",
    "07AAAAA0000A1Z, 4",
    "37AAAAA0000A1Z, 1"
  })
  void theCheckCharacterFollowsFromTheOthers(String first14, char check) {
    assertThat(Gstin.checkCharacterOf(first14)).isEqualTo(check);
    assertThat(Gstin.hasRightCheckCharacter(first14 + check)).isTrue();
  }

  @Test
  void onlyOneLastCharacterIsRight() {
    assertThat(SIGNS.chars().filter(sign -> Gstin.hasRightCheckCharacter("09AAAAA0000A1Z" + (char) sign)).count())
        .isEqualTo(1);
  }

  /** Whatever single character somebody types wrong, at whatever place, the number is refused. */
  @Test
  void oneWrongCharacterIsAlwaysNoticed() {
    var missed = new ArrayList<String>();
    int tried = 0;
    for (int at = 0; at < OURS.length(); at++) {
      for (char sign : SIGNS.toCharArray()) {
        if (sign == OURS.charAt(at)) {
          continue;
        }
        String mistyped = OURS.substring(0, at) + sign + OURS.substring(at + 1);
        tried++;
        if (Gstin.hasRightCheckCharacter(mistyped)) {
          missed.add(mistyped);
        }
      }
    }
    assertThat(tried).isEqualTo(15 * 35);
    assertThat(missed).isEmpty();
  }

  @Test
  void twoDigitsThatChangedPlacesAreNoticed() {
    assertThat(Gstin.hasRightCheckCharacter("90AAAAA0000A1Z0")).isFalse();
    assertThat(Gstin.hasRightCheckCharacter("09AAAAA000A01Z0")).isFalse();
  }

  @Test
  void theFirstTwoDigitsAreThoseOfTheState() {
    assertThat(List.of(IndianState.values()).stream().filter(state -> Gstin.isOf(state, OURS)))
        .containsExactly(IndianState.UTTAR_PRADESH);
    assertThat(Gstin.isOf(IndianState.KARNATAKA, "29AAAAA0000A1ZY")).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "09AAAAA0000A1Z",
        "09AAAAA0000A1Z00",
        "09aaaaa0000a1z0",
        "9AAAAAA0000A1Z0",
        "09AAAA00000A1Z0",
        "09AAAAAA000A1Z0",
        "09AAAAA000011Z0",
        "09AAAAA0000A0Z0",
        "09AAAAA0000A1Y0",
        "09AAAAA0000A1Z-",
        " 09AAAAA0000A1Z0",
      })
  void otherFormsAreRefused(String text) {
    assertThat(text).doesNotMatch(Gstin.FORM);
  }

  @ParameterizedTest
  @ValueSource(strings = {OURS, "09AAAAA0000A2ZZ", "09AAAAA0000AAZ0", "29AAAAA0000A1ZY"})
  void theFormOfAShopIsTaken(String text) {
    assertThat(text).matches(Gstin.FORM);
  }
}
