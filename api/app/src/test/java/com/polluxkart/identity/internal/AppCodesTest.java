package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AppCodesTest {

  /** From RFC 6238, appendix B, which has eight digits. An app shows the last six. */
  private static final byte[] KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

  @ParameterizedTest
  @CsvSource({
    "59, 94287082",
    "1111111109, 07081804",
    "1111111111, 14050471",
    "1234567890, 89005924",
    "2000000000, 69279037",
    "20000000000, 65353130"
  })
  void givesTheCodesOfTheStandard(long second, String code) {
    assertThat(AppCodes.codeAt(second / 30, KEY)).isEqualTo(code.substring(2));
  }

  @ParameterizedTest
  @CsvSource({"-31, false", "-30, true", "0, true", "29, true", "59, true", "60, false"})
  void takesTheCodeBeforeAndTheOneAfter(long secondsLater, boolean taken) {
    var start = Instant.ofEpochSecond(1_111_111_110);
    String code = AppCodes.codeAt(start.getEpochSecond() / 30, KEY);

    var step = AppCodes.stepOf(code, KEY, start.plusSeconds(secondsLater));

    assertThat(step.isPresent()).isEqualTo(taken);
    step.ifPresent(found -> assertThat(found).isEqualTo(start.getEpochSecond() / 30));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "0", "050470", "50471", "0050471", "14050471", "٠٥٠٤٧١"})
  void refusesEverythingElse(String code) {
    assertThat(AppCodes.stepOf(code, KEY, Instant.ofEpochSecond(1_111_111_111))).isEmpty();
  }

  /** From RFC 4648, without the signs that fill it up. The last one is the key above. */
  @ParameterizedTest
  @CsvSource({
    "f, MY",
    "fo, MZXQ",
    "foo, MZXW6",
    "foob, MZXW6YQ",
    "fooba, MZXW6YTB",
    "foobar, MZXW6YTBOI",
    "12345678901234567890, GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
  })
  void writesTheKeyAsAnAppReadsIt(String key, String readable) {
    assertThat(AppCodes.readable(key.getBytes(StandardCharsets.US_ASCII))).isEqualTo(readable);
  }

  @Test
  void everyKeyIsNew() {
    assertThat(AppCodes.newKey()).hasSize(20).isNotEqualTo(AppCodes.newKey());
  }
}
