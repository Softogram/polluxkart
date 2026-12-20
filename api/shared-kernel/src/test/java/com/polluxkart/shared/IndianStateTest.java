package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IndianStateTest {

  @Test
  void thereAre28StatesAnd8UnionTerritoriesEachWithItsOwnNumber() {
    assertThat(Arrays.stream(IndianState.values()).map(IndianState::gstCode))
        .hasSize(36)
        .doesNotHaveDuplicates()
        .allMatch(code -> code.matches("[0-3][0-9]"));
  }

  /** Some of them changed when states were divided or joined. */
  @ParameterizedTest
  @CsvSource({
    "MAHARASHTRA, 27",
    "DELHI, 07",
    "TELANGANA, 36",
    "ANDHRA_PRADESH, 37",
    "LADAKH, 38",
    "DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU, 26"
  })
  void theTaxOfficeKnowsThemByTheseNumbers(IndianState state, String gstCode) {
    assertThat(state.gstCode()).isEqualTo(gstCode);
  }
}
