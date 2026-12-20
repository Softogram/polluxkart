package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import contractfixtures.bad.samples.api.HalfFilled;
import contractfixtures.good.stock.api.Outcome;
import contractfixtures.good.stock.api.Pincode;
import contractfixtures.good.stock.api.Reservation;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Any service can move to its own server one day. That works only if everything it exchanges with the
 * others can be turned into bytes and back with nothing lost, which is checked here on every build.
 */
class ServiceContractsTest {

  private static final String BAD = "contractfixtures.bad.";

  @Test
  void everyRealContractCanCrossANetwork() {
    assertThat(ContractCheck.ofTheRealServices().problems()).isEmpty();
  }

  @Test
  void aContractThatFollowsTheRulesIsAccepted() {
    var samples =
        new ContractSamples()
            .with(new Pincode("560001"))
            .with(
                new Reservation(Outcome.RESERVED, "r-1", 0),
                new Reservation(Outcome.INSUFFICIENT, null, 3));
    var check = new ContractCheck("contractfixtures.good", samples);

    assertThat(check.problems()).isEmpty();
    // Without this, a check that never looked at anything would pass.
    assertThat(check.crossings())
        .contains(
            "StockApi.levels, argument 1",
            "StockApi.levels, result",
            "StockApi.reserve, argument 2",
            "StockApi.deliverTo, argument 1",
            "StockLevel",
            "StockRanOut",
            "StockErrorCode",
            "Money")
        .doesNotContain("StockApi.deliverTo, result");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ForbiddenTypes.rupees uses double",
        "ForbiddenTypes.rating uses float",
        "ForbiddenTypes.tax uses java.math.BigDecimal",
        "ForbiddenTypes.note uses java.util.Optional<java.lang.String>",
        "ForbiddenTypes.extras uses java.lang.Object",
        "ForbiddenTypes.byNumber uses java.util.Map<java.lang.Integer, java.lang.String>",
        "ForbiddenTypes.anything uses java.lang.Object",
        "ForbiddenTypes.lines uses java.util.stream.Stream<java.lang.String>",
        "ForbiddenTypes.file uses byte[]",
        "ForbiddenTypes.status uses org.springframework.http.HttpStatus",
        "ForbiddenTypes.insideAList uses java.lang.StringBuilder",
        "ForbiddenTypes.generic uses T",
        "TypesApi.find, argument 1 uses java.util.function.Consumer<java.lang.String>",
        "TypesApi.find, result uses java.util.Optional<java.lang.String>"
      })
  void aTypeThatCannotCrossIsNamed(String problem) {
    assertThat(problemsIn("types")).anySatisfy(found -> assertThat(found).startsWith(problem + ","));
  }

  @Test
  void aContractHoldsOnlyApiInterfacesRecordsAndEnums() {
    assertThat(problemsIn("shape"))
        .hasSize(2)
        .anySatisfy(problem -> assertThat(problem).startsWith("NotARecord must be"))
        .anySatisfy(problem -> assertThat(problem).startsWith("StockLookup must be"));
  }

  @Test
  void aRecordThatLosesAValueOnTheWayIsRefused() {
    assertThat(problemsIn("lossy"))
        .hasSize(2)
        .anySatisfy(problem -> assertThat(problem).startsWith("MasksItsValue changed on the way"))
        .anySatisfy(
            problem ->
                assertThat(problem).startsWith("HidesWhatItLost changed on the way").endsWith("[[lost]]"));
  }

  @Test
  void aRecordThatRefusesTheAutomaticSampleAsksForOne() {
    assertThat(problemsIn("samples"))
        .singleElement()
        .asString()
        .startsWith("NeedsASample needs a sample")
        .contains("only digits");
  }

  @Test
  void aSampleThatLeavesAFieldEmptyIsRefused() {
    var samples = new ContractSamples().with(new HalfFilled("text", null, false, 0, List.of()));

    assertThat(new ContractCheck(BAD + "samples", samples).problems())
        .filteredOn(problem -> problem.startsWith("HalfFilled"))
        .extracting(problem -> problem.split(" is empty in every sample")[0])
        .containsExactly(
            "HalfFilled.missing", "HalfFilled.flag", "HalfFilled.count", "HalfFilled.lines");
  }

  @Test
  void twoErrorsWithTheSameCodeAreRefused() {
    assertThat(problemsIn("errors"))
        .singleElement()
        .asString()
        .startsWith("RepeatedErrorCode uses the code stock_not_found more than once");
  }

  private static List<String> problemsIn(String fixture) {
    return new ContractCheck(BAD + fixture, new ContractSamples()).problems();
  }
}
