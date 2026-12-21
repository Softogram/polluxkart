package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Statements;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.shared.IndianState;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What everybody may learn about delivery to a pincode, asked by a stranger without a cookie, as the page of
 * a product asks it from the browser. Each test takes pincodes of its own, and puts the zones back as a new
 * shop has them.
 */
@IntegrationTest
class DeliveryEstimateTest {

  private static final String ESTIMATE = "/api/v1/delivery-estimate?pincode=";

  /** Pincodes that no other test uses: 600000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(600_000);

  @LocalServerPort private int port;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser stranger;
  private String lucknow;
  private String leh;

  @BeforeEach
  void twoPincodesInTwoZones() {
    stranger = new Browser(port);
    int first = NEXT.getAndAdd(10);
    lucknow = String.valueOf(first);
    leh = String.valueOf(first + 1);
    directory.importDirectory(
        "pincode,district,statename\n"
            + lucknow
            + ",LUCKNOW,UTTAR PRADESH\n"
            + leh
            + ",LEH,LADAKH\n");
  }

  @AfterEach
  void zonesAsANewShopHasThem() {
    database.update(
        "UPDATE inventory.delivery_zones SET rule = 'NOT_DECIDED', fewest_days = NULL, most_days = NULL");
  }

  /** Nobody has said anything about a zone yet, so the shop promises nothing and refuses nothing. */
  @Test
  void aZoneThatNobodyDecidedPromisesNothing() {
    assertThat(estimate(lucknow))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"NOT_DECIDED\",\"district\":\"Lucknow\",\"state\":\"UTTAR_PRADESH\",\"fewestDays\":null,\"mostDays\":null}"
                .formatted(lucknow));
  }

  @Test
  void aZoneWithDaysSaysThemAtOnce() {
    zone("UTTAR_PRADESH", "IN_DAYS", 2, 4);

    assertThat(estimate(lucknow))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"IN_DAYS\",\"district\":\"Lucknow\",\"state\":\"UTTAR_PRADESH\",\"fewestDays\":2,\"mostDays\":4}"
                .formatted(lucknow));
    assertThat(estimate(leh)).as("another zone keeps its own answer").contains("\"NOT_DECIDED\"");

    zone("UTTAR_PRADESH", "IN_DAYS", 3, 3);
    assertThat(estimate(lucknow)).contains("\"fewestDays\":3,\"mostDays\":3");
  }

  @Test
  void aZoneThatIsNotDeliveredToIsAnAnswerAndNoError() {
    zone("LADAKH", "NOT_DELIVERED", null, null);

    assertThat(estimate(leh))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"NOT_DELIVERED\",\"district\":\"Leh\",\"state\":\"LADAKH\",\"fewestDays\":null,\"mostDays\":null}"
                .formatted(leh));
  }

  @Test
  void aPincodeThatTheDirectoryDoesNotHaveIsUnknown() {
    zone("UTTAR_PRADESH", "IN_DAYS", 2, 4);
    String nowhere = String.valueOf(Integer.parseInt(lucknow) + 9);

    assertThat(estimate(nowhere))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"UNKNOWN_PINCODE\",\"district\":null,\"state\":null,\"fewestDays\":null,\"mostDays\":null}"
                .formatted(nowhere));
  }

  /** The page and checkout get the same answer, so they can never disagree. */
  @Test
  void checkoutGetsTheSameAnswerAsThePage() {
    zone("UTTAR_PRADESH", "IN_DAYS", 2, 4);
    zone("LADAKH", "NOT_DELIVERED", null, null);

    assertThat(inventory.deliveryEstimate(new Pincode(lucknow)))
        .isEqualTo(new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4));
    assertThat(inventory.deliveryEstimate(new Pincode(leh)))
        .isEqualTo(new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, "Leh", IndianState.LADAKH, null, null));
    assertThat(inventory.deliveryEstimate(new Pincode("999999"))).isEqualTo(DeliveryEstimate.unknown());
  }

  @Test
  void onePincodeTakesOneQuestion() {
    zone("UTTAR_PRADESH", "IN_DAYS", 2, 4);

    assertThat(statements.causedBy(() -> stranger.get(ESTIMATE + lucknow), "inventory")).isEqualTo(1);
    assertThat(statements.causedBy(() -> stranger.get(ESTIMATE + "999999"), "inventory")).isEqualTo(1);
  }

  /** A pincode is text with six digits, and the first is never 0. */
  @Test
  void whatCannotBeAPincodeIsRefused() {
    for (String query :
        List.of(
            "/api/v1/delivery-estimate",
            ESTIMATE,
            ESTIMATE + "22600",
            ESTIMATE + "2260011",
            ESTIMATE + "022600",
            ESTIMATE + "22600a",
            ESTIMATE + "%20226001",
            ESTIMATE + "226%20001")) {
      Answer answer = stranger.get(query);
      assertThat(answer.status()).as(query).isEqualTo(400);
      assertThat(answer.code()).as(query).isEqualTo("validation_failed");
      assertThat(answer.body()).as(query).contains("\"field\":\"pincode\"");
    }
  }

  /** A change of a zone shows on the very next question, so no proxy and no browser may keep it. */
  @Test
  void theAnswerIsNeverKept() throws Exception {
    HttpResponse<String> answer =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + ESTIMATE + lucknow)).build(),
                HttpResponse.BodyHandlers.ofString());

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    assertThat(answer.headers().allValues("Set-Cookie")).isEmpty();
  }

  /** The limit of every connection covers it, as it covers everything else. */
  @Test
  void aVisitorWhoAsksTooOftenIsRefused() {
    var flood = new Browser(port, "203.0.113.122");
    // The limit gives back ten a second while this runs, so count until the first refusal. A loop needs an end.
    int accepted = 0;
    Answer answer = flood.get(ESTIMATE + lucknow);
    while (answer.status() == 200 && accepted < 5_000) {
      accepted++;
      answer = flood.get(ESTIMATE + lucknow);
    }

    assertThat(answer.status()).isEqualTo(429);
    assertThat(answer.code()).isEqualTo("rate_limited");
    assertThat(accepted).as("600 a minute").isGreaterThanOrEqualTo(600).isLessThan(5_000);
    assertThat(stranger.get(ESTIMATE + lucknow).status()).as("somebody else").isEqualTo(200);
  }

  private String estimate(String pincode) {
    Answer answer = stranger.get(ESTIMATE + pincode);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return answer.body();
  }

  private void zone(String state, String rule, Integer fewest, Integer most) {
    database.update(
        "UPDATE inventory.delivery_zones SET rule = ?, fewest_days = ?, most_days = ? WHERE state = ?",
        rule,
        fewest,
        most,
        state);
  }
}
