package com.polluxkart.shipping.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.ServiceException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What an admin may write as a tracking page, and the links that are made from it. */
class TrackingPageTest {

  private static final String PATH = "https://courier.example/track/{number}";
  private static final String QUERY = "https://courier.example/track?awb={number}";

  @ParameterizedTest
  @ValueSource(
      strings = {
        PATH,
        QUERY,
        "https://courier.example/#/{number}",
        "https://courier.example/?a=1&awb={number}&b=2",
        "https://www.courier.example:8443/t/{number}/details",
        "https://courier.example/t?q={number}&from=@shop",
        "https://courier.example?{number}",
        "https://courier.example#{number}"
      })
  void aTrackingPageIsKeptAsTyped(String typed) {
    assertThat(TrackingPage.of(typed).text()).isEqualTo(typed);
    assertThat(TrackingPage.of("  " + typed + " \t").text()).isEqualTo(typed);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   ", "\t"})
  void nothingMeansNoTrackingPage(String typed) {
    assertThat(TrackingPage.of(typed)).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://courier.example/{number}",
        "HTTPS://courier.example/{number}",
        "courier.example/{number}",
        "www.courier.example/{number}",
        "ftp://courier.example/{number}",
        "javascript:alert('{number}')",
        "//courier.example/{number}",
        "https:/courier.example/{number}"
      })
  void onlyHttpsIsTaken(String typed) {
    assertRefused(typed, ShippingErrorCode.TRACKING_PAGE_NOT_HTTPS);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://courier.example/track/1234567890",
        "https://courier.example/{number}/{number}",
        "https://courier.example/{Number}",
        "https://courier.example/{NUMBER}",
        "https://courier.example/{awb}",
        "https://courier.example/{ number }",
        "https://courier.example/{number}}",
        "https://courier.example/{{number}",
        "https://courier.example/{number}?x={y}",
        "https://courier.example/number"
      })
  void theNumberStandsThereOnceAndAlone(String typed) {
    assertRefused(typed, ShippingErrorCode.TRACKING_PAGE_WITHOUT_NUMBER);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://courier .example/{number}",
        "https://courier.example/a b/{number}",
        "https://courier.example\\@evil.example/{number}",
        "https://courier.example/<b>/{number}",
        "https://courier.example/\"/{number}",
        "https://courier.example/a|b/{number}",
        "https://courier.example/^/{number}",
        "https://courier.example/`/{number}",
        "https://cöurier.example/{number}",
        "https://courier.example/trâck/{number}",
        "https://courier.example/ट्रैक/{number}",
        "https://user@courier.example/{number}",
        "https://courier.example@evil.example/{number}",
        "https://user:secret@courier.example/{number}",
        "https:///{number}",
        "https://:443/{number}",
        "https://courier.example/%zz/{number}",
        "https://courier.example:port/{number}",
        "https://[courier.example]/{number}"
      })
  void aTrackingPageIsAPlainWebAddressOfAWebsite(String typed) {
    assertRefused(typed, ShippingErrorCode.TRACKING_PAGE_INVALID);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://{number}.courier.example/",
        "https://courier.example{number}",
        "https://courier.example{number}/track",
        "https://courier{number}.example/",
        "https://courier.example:{number}/"
      })
  void theNumberStandsAfterTheNameOfTheWebsite(String typed) {
    assertRefused(typed, ShippingErrorCode.TRACKING_PAGE_NUMBER_TOO_EARLY);
  }

  @Test
  void theFourRefusalsAreForAdminsAndSayWhatIsWrong() {
    for (ShippingErrorCode code :
        new ShippingErrorCode[] {
          ShippingErrorCode.TRACKING_PAGE_NOT_HTTPS,
          ShippingErrorCode.TRACKING_PAGE_WITHOUT_NUMBER,
          ShippingErrorCode.TRACKING_PAGE_INVALID,
          ShippingErrorCode.TRACKING_PAGE_NUMBER_TOO_EARLY
        }) {
      assertThat(code.code()).startsWith("tracking_page_");
      assertThat(code.title()).isNotBlank();
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          1234567890       | 1234567890
          EE123456789IN    | EE123456789IN
          a-b.c_d~e        | a-b.c_d~e
          AB/12            | AB%2F12
          AB?12            | AB%3F12
          AB#12            | AB%2312
          AB&awb=1         | AB%26awb%3D1
          100%             | 100%25
          A+B              | A%2BB
          A B              | A%20B
          a@b:c            | a%40b%3Ac
          ../../admin      | ..%2F..%2Fadmin
          é                | %C3%A9
          ट                 | %E0%A4%9F
          """)
  void aNumberIsEncodedAsOnePiece(String number, String encoded) {
    assertThat(TrackingPage.encoded(number)).isEqualTo(encoded);
    assertThat(link(PATH, number)).isEqualTo("https://courier.example/track/" + encoded);
    assertThat(link(QUERY, number)).isEqualTo("https://courier.example/track?awb=" + encoded);
  }

  /** The browser reads the parts of the link as the template has them, and the whole number in its place. */
  @Test
  void signsOfTheNumberEndNoPartOfTheAddress() {
    String number = "AB/12?x=1#top&y=2 %";

    URI inThePath = URI.create(link("https://courier.example/t/{number}/info?lang=en", number));
    assertThat(inThePath.getHost()).isEqualTo("courier.example");
    assertThat(inThePath.getPath()).isEqualTo("/t/" + number + "/info");
    assertThat(inThePath.getQuery()).isEqualTo("lang=en");
    assertThat(inThePath.getFragment()).isNull();

    URI inTheQuery = URI.create(link("https://courier.example/t?awb={number}&lang=en", number));
    assertThat(inTheQuery.getPath()).isEqualTo("/t");
    assertThat(inTheQuery.getRawQuery()).isEqualTo("awb=AB%2F12%3Fx%3D1%23top%26y%3D2%20%25&lang=en");
    assertThat(inTheQuery.getQuery()).isEqualTo("awb=" + number + "&lang=en");
    assertThat(inTheQuery.getFragment()).isNull();
  }

  @Test
  void noSignOfANumberLeadsToAnotherWebsite() {
    for (String template :
        new String[] {
          PATH, QUERY, "https://courier.example/#{number}", "https://courier.example:8443/{number}"
        }) {
      for (char sign = '!'; sign <= '~'; sign++) {
        String number = sign + "evil.example" + sign + "@x" + sign;

        URI built = URI.create(link(template, number));

        assertThat(built.getScheme()).isEqualTo("https");
        assertThat(built.getHost()).as("%s with %s", template, number).isEqualTo("courier.example");
        assertThat(built.getRawUserInfo()).isNull();
      }
    }
  }

  /** No tracking page reaches the second door, so it is tried here with links that a hole would make. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://courier.example/track/1",
        "https://evil.example/track/1",
        "https://courier.example.evil.example/track/1",
        "https://courier.example@evil.example/track/1",
        "//courier.example/track/1",
        "https://courier.example/track/1 2",
        "https://courier.example/track/{1}"
      })
  void theSecondDoorLetsNoLinkLeaveTheWebsite(String link) {
    assertThatThrownBy(() -> TrackingPage.onWebsite(link, "courier.example"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void theSecondDoorLetsALinkOnTheWebsiteThrough() {
    String link = "https://courier.example/track?awb=AB%2F1#top";

    assertThat(TrackingPage.onWebsite(link, "courier.example")).isEqualTo(link);
  }

  private static String link(String template, String number) {
    return TrackingPage.of(template).linkFor(new TrackingNumber(number));
  }

  private static void assertRefused(String typed, ShippingErrorCode code) {
    assertThatThrownBy(() -> TrackingPage.of(typed))
        .isInstanceOf(ServiceException.class)
        .extracting(e -> ((ServiceException) e).errorCode())
        .isEqualTo(code);
  }
}
