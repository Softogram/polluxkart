package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

  /** The territories without a legislature. Delhi, Puducherry and Jammu and Kashmir have one, and charge SGST. */
  @Test
  void fiveUnionTerritoriesChargeUtgst() {
    assertThat(Arrays.stream(IndianState.values()).filter(IndianState::chargesUtgst))
        .containsExactlyInAnyOrder(
            IndianState.ANDAMAN_AND_NICOBAR_ISLANDS,
            IndianState.CHANDIGARH,
            IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU,
            IndianState.LADAKH,
            IndianState.LAKSHADWEEP);
  }

  /** An email writes a state as the website does, and the website's list is the one that people have read. */
  @Test
  void eachStateIsWrittenAsTheWebsiteWritesIt() throws IOException {
    Map<String, String> website =
        Pattern.compile("\\n  ([A-Z_]+): '([^']+)',")
            .matcher(Files.readString(Path.of("../../web/src/lib/address.ts")))
            .results()
            .collect(Collectors.toMap(match -> match.group(1), match -> match.group(2)));

    assertThat(website).as("the list of the website").hasSize(36);
    assertThat(
            Arrays.stream(IndianState.values())
                .collect(Collectors.toMap(IndianState::name, IndianState::inWords)))
        .isEqualTo(website);
  }
}
