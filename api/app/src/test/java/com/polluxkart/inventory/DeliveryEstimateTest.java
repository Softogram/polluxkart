package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Statements;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaContent;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What everybody may learn about delivery to a pincode, asked by a stranger without a cookie, as the page of
 * a product asks it from the browser. Each test takes pincodes of its own, and puts the delivery areas back
 * as a new shop has them.
 */
@IntegrationTest
class DeliveryEstimateTest {

  private static final String ESTIMATE = "/api/v1/delivery-estimate?pincode=";

  /** Pincodes that no other test uses: 600000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(600_000);

  /** Who adds the areas. The audit log keeps any id. */
  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private DeliveryAreas areas;

  private Browser stranger;
  private String lucknow;
  private String leh;

  @BeforeEach
  void twoPincodesInTwoStates() {
    stranger = new Browser(port);
    int first = NEXT.getAndAdd(10);
    lucknow = String.valueOf(first);
    leh = String.valueOf(first + 1);
    directory.importDirectory(
        Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95", leh + ",LEH,LADAKH,34.16,77.58"));
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /** Nobody has said anything about "Everywhere else" yet, so the shop promises nothing and refuses nothing. */
  @Test
  void aPincodeThatNobodyDecidedPromisesNothing() {
    assertThat(estimate(lucknow))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"NOT_DECIDED\",\"district\":\"Lucknow\",\"state\":\"UTTAR_PRADESH\",\"fewestDays\":null,\"mostDays\":null,\"cashOnDelivery\":false}"
                .formatted(lucknow));
  }

  @Test
  void anAreaWithDaysSaysThemAtOnce() {
    area(Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, false));

    assertThat(estimate(lucknow))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"IN_DAYS\",\"district\":\"Lucknow\",\"state\":\"UTTAR_PRADESH\",\"fewestDays\":2,\"mostDays\":4,\"cashOnDelivery\":false}"
                .formatted(lucknow));
    assertThat(estimate(leh)).as("a pincode of no area keeps its own answer").contains("\"NOT_DECIDED\"");

    area(Areas.inDays("Lucknow", Areas.district(IndianState.UTTAR_PRADESH, "Lucknow"), 3, 3, true));
    assertThat(estimate(lucknow)).contains("\"fewestDays\":3,\"mostDays\":3,\"cashOnDelivery\":true");
  }

  @Test
  void anAreaThatIsNotDeliveredToIsAnAnswerAndNoError() {
    area(Areas.notDelivered("Ladakh", Areas.states(IndianState.LADAKH)));

    assertThat(estimate(leh))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"NOT_DELIVERED\",\"district\":\"Leh\",\"state\":\"LADAKH\",\"fewestDays\":null,\"mostDays\":null,\"cashOnDelivery\":false}"
                .formatted(leh));
  }

  @Test
  void aPincodeThatTheDirectoryDoesNotHaveIsUnknown() {
    area(Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true));
    String nowhere = String.valueOf(Integer.parseInt(lucknow) + 9);
    area(Areas.inDays("A list", Areas.pincodes(nowhere), 1, 1, true));

    assertThat(estimate(nowhere))
        .isEqualTo(
            "{\"pincode\":\"%s\",\"outcome\":\"UNKNOWN_PINCODE\",\"district\":null,\"state\":null,\"fewestDays\":null,\"mostDays\":null,\"cashOnDelivery\":false}"
                .formatted(nowhere));
  }

  /** The page and checkout get the same answer, so they can never disagree. */
  @Test
  void checkoutGetsTheSameAnswerAsThePage() {
    area(Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true));
    area(Areas.notDelivered("Ladakh", Areas.states(IndianState.LADAKH)));

    assertThat(inventory.deliveryEstimate(new Pincode(lucknow)))
        .isEqualTo(
            new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4, true));
    assertThat(inventory.deliveryEstimate(new Pincode(leh)))
        .isEqualTo(
            new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, "Leh", IndianState.LADAKH, null, null, false));
    assertThat(inventory.deliveryEstimate(new Pincode("999999"))).isEqualTo(DeliveryEstimate.unknown());
  }

  /** Checkout reads the same record, so it can never be told that cash is fine where nobody delivers. */
  @Test
  void anAnswerNeverOffersCashWithoutDays() {
    for (DeliveryOutcome outcome : List.of(DeliveryOutcome.NOT_DELIVERED, DeliveryOutcome.NOT_DECIDED)) {
      assertThatThrownBy(() -> new DeliveryEstimate(outcome, "Leh", IndianState.LADAKH, null, null, true))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("cash on delivery only where the shop delivers in days");
    }
    assertThatThrownBy(
            () -> new DeliveryEstimate(DeliveryOutcome.UNKNOWN_PINCODE, null, null, null, null, true))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("cash on delivery only where the shop delivers in days");
    assertThat(new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Leh", IndianState.LADAKH, 1, 1, true).cashOnDelivery())
        .isTrue();
  }

  /** However many areas and parts there are. */
  @Test
  void onePincodeTakesOneQuestion() {
    area(Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, false));
    area(Areas.inDays("Lucknow", Areas.district(IndianState.UTTAR_PRADESH, "Lucknow"), 1, 2, true));
    area(Areas.inDays("A list", Areas.pincodes(leh, "999998"), 5, 6, false));
    area(Areas.inDays("A circle", Areas.circle("26.85", "80.95", 20_000), 1, 1, true));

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

  /** A change of an area shows on the very next question, so no proxy and no browser may keep it. */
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

  /** First in the list, so that it answers for what it covers. */
  private void area(AreaContent content) {
    areas.add(ADMIN, content, AreaPlace.FIRST);
  }
}
