package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.ErrorReport.Fact;
import com.polluxkart.ErrorReport.Failure;
import com.polluxkart.ErrorReport.Frame;
import com.polluxkart.ErrorReport.Source;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What may stand in a report. Whatever somebody puts in by mistake must not get further than this type. */
class ErrorReportTest {

  private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

  @ParameterizedTest
  @CsvSource({
    "EVENT,      request_failed",
    "CODE,       internal_error",
    "CODE,       react-418",
    "METHOD,     POST",
    "ROUTE,      /api/v1/orders/{number}/payments",
    "ROUTE,      /**",
    "LISTENER,   order.confirmation_email",
    "JOB,        payment_reconciliation",
    "LOGGER,     org.apache.catalina.core.ContainerBase.[Tomcat]",
    "REQUEST_ID, 0192f7c4-2b1e-7a3d-9c55-1f0e8a6b2d11",
    "PAGE,       /account/orders/[number]",
    "REFERENCE,  1234567890@E394",
    "BROWSER,    Samsung Internet on Android"
  })
  void aFactOfItsOwnFormIsKept(Fact fact, String value) {
    assertThat(with(fact, value).facts()).containsExactly(Map.entry(fact, value));
  }

  /** A phone number and a name are the hard ones: they look like a number of ours, and like a word. */
  @ParameterizedTest
  @EnumSource
  void noFactCanHoldWhatIsPersonal(Fact fact) {
    for (String personal :
        List.of(
            "asha@example.com",
            "+91 98765 43210",
            "12, MG Road, Bengaluru 560001",
            "/account?email=asha@example.com",
            "/orders/PK-2026-000123?token=abc",
            "Asha Verma\nPriya",
            "")) {
      assertThat(with(fact, personal).facts()).as(fact + ": " + personal).isEmpty();
    }
  }

  /** Whoever calls the API may name the request, within our limits for such a name. */
  @ParameterizedTest
  @ValueSource(strings = {"9876543210", "asha-verma-9876543210", "0192F7C4-2B1E-7A3D-9C55-1F0E8A6B2D11x"})
  void aRequestIdThatWeDidNotMakeIsLeftOut(String name) {
    assertThat(with(Fact.REQUEST_ID, name).facts()).isEmpty();
  }

  @Test
  void aFactThatIsNotKnownIsLeftOut() {
    assertThat(new ErrorReport(NOW, Source.API, List.of(), Collections.singletonMap(Fact.CODE, null)).facts())
        .isEmpty();
  }

  @Test
  void aNameThatIsASentenceIsNotAName() {
    var frame = new Frame("Asha Verma", "asha@example.com wrote", "MG Road 12", 7, 0, true);
    assertThat(frame).isEqualTo(new Frame("?", "?", "?", 7, null, true));
    assertThat(new Failure("no stock for Asha", List.of()).type()).isEqualTo("?");
    assertThat(new Frame("com.polluxkart.Shop$$SpringCGLIB$$0", "<init>", "Shop.java", 7, null, true).module())
        .as("a name that Spring made")
        .isEqualTo("com.polluxkart.Shop$$SpringCGLIB$$0");
  }

  /** An endless recursion has thousands of lines, and Sentry refuses a report that is too long. */
  @Test
  void keepsTheNearestCallsAndTheFirstCauses() {
    var calls =
        java.util.stream.IntStream.rangeClosed(1, 5000)
            .mapToObj(line -> new Frame("Shop", "again", "Shop.java", line, null, true))
            .toList();
    var report =
        new ErrorReport(NOW, Source.API, Collections.nCopies(20, new Failure("StackOverflowError", calls)), Map.of());

    assertThat(report.failures()).hasSize(5);
    assertThat(report.failures().getFirst().frames())
        .hasSize(60)
        .first()
        .extracting(Frame::line)
        .isEqualTo(1);
  }

  /** Which reports are of the same failure, and so not sent twice in one hour. */
  @Test
  void theNearestLineOfOurOwnDecidesWhichFailureItIs() {
    var library = new Frame("java.util.Optional", "orElseThrow", "Optional.java", 377, null, false);
    var ours = new Frame("com.polluxkart.Shop", "sell", "Shop.java", 12, null, true);
    var elsewhere = new Frame("com.polluxkart.Shop", "sell", "Shop.java", 90, null, true);

    assertThat(of(library, ours).failure()).isEqualTo(of(ours).failure()).isNotEqualTo(of(elsewhere).failure());
    assertThat(of(library).failure()).isNotEqualTo(of(ours).failure());
    assertThat(with(Fact.JOB, "expiry").failure()).isNotEqualTo(with(Fact.JOB, "reconciliation").failure());
    assertThat(with(Fact.REQUEST_ID, "0192f7c4-2b1e-7a3d-9c55-1f0e8a6b2d11").failure())
        .as("another shopper, the same failure")
        .isEqualTo(with(Fact.REQUEST_ID, "0192f7c4-2b1e-7a3d-9c55-1f0e8a6b2d12").failure());
  }

  private static ErrorReport of(Frame... frames) {
    return new ErrorReport(NOW, Source.API, List.of(new Failure("NoSuchElementException", List.of(frames))), Map.of());
  }

  private static ErrorReport with(Fact fact, String value) {
    return new ErrorReport(NOW, Source.API, List.of(), Map.of(fact, value));
  }
}
