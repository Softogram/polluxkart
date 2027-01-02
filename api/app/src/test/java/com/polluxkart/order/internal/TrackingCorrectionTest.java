package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Correcting.assertCorrected;
import static com.polluxkart.order.internal.Correcting.leftWith;
import static com.polluxkart.order.internal.Correcting.linkOf;
import static com.polluxkart.order.internal.Correcting.replacementLeftWith;
import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Correcting.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An admin corrects a mistyped tracking number while its parcel is on its way (#453), over the address of the admin's
 * page of the order, with orders placed through the checkout and shipped with a real parcel. What follows the
 * correction, shipping told again and the email, runs after it, so every check of it waits for the listeners. The ids
 * are those of docs/design/test/issue-453-correct-tracking-number.md.
 */
@IntegrationTest
class TrackingCorrectionTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Correcting correcting;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    correcting = new Correcting(shop, people, port);
    shopper = correcting.cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    correcting.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * C1: the number typed with spaces at its ends is tidied, the answer and the admin's page show the right number and
   * its link at once, and both services keep one row of it. The parcel keeps the number that it left with.
   */
  @Test
  void anAdminCorrectsTheNumberOfAParcelOnItsWay() {
    Placed order = correcting.shipped(shopper);
    String wrong = leftWith(order);
    String right = "AWB-RIGHT-" + order.number();

    JsonNode answer =
        assertCorrected(
            correcting.correct(order, wrong, "  " + right + " ", UUID.randomUUID()), order, "SALE", right);

    assertThat(answer.required("shipment").required("trackingLink").asString()).isEqualTo(linkOf(right));
    JsonNode read = correcting.adminRead(order);
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo(right);
    assertThat(read.required("shipment").required("trackingLink").asString()).isEqualTo(linkOf(right));
    assertThat(read.required("shipRequest").required("trackingNumber").asString())
        .as("how the shipping began stays as it was")
        .isEqualTo(wrong);
    assertThat(read.required("correctableParcel").asString()).isEqualTo("SALE");
    assertThat(read.required("trackingCorrections"))
        .singleElement()
        .satisfies(
            made -> {
              assertThat(made.propertyNames()).containsExactly("parcel", "from", "to", "byId", "at");
              assertThat(made.required("parcel").asString()).isEqualTo("SALE");
              assertThat(made.required("from").asString()).isEqualTo(wrong);
              assertThat(made.required("to").asString()).isEqualTo(right);
              assertThat(made.required("byId").asString()).isEqualTo(correcting.admin.id().toString());
              assertThat(made.required("at").asString()).isEqualTo(answer.required("correctedAt").asString());
            });
    Facts facts = correcting.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.corrections()).containsExactly("SALE 1 " + wrong + " " + right + " " + correcting.admin.id());
    assertThat(facts.shipped()).containsExactly("1 " + wrong + " " + right);
    assertThat(facts.parcels()).containsExactly(wrong + " IN_TRANSIT");
    assertThat(facts.entries()).isOne();
    assertThat(facts.emails()).isOne();
  }

  /** C2: the shopper's page of the order, and the shopper's copy of their data, show the right number and link. */
  @Test
  void theShopperReadsTheRightNumberEverywhere() {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    JsonNode page = ShippingReplacements.shopperRead(shopper, order);
    assertThat(page.required("shipment").required("trackingNumber").asString()).isEqualTo(right);
    assertThat(page.required("shipment").required("trackingLink").asString()).isEqualTo(linkOf(right));
    Answer copied = shopper.person().browser().post("/api/v1/me/data-export", Map.of());
    assertThat(copied.status()).as(copied.body()).isEqualTo(200);
    assertThat(
            JSON.readTree(copied.body()).path("shipments").valueStream()
                .map(parcel -> parcel.path("trackingNumber").asString()))
        .containsExactly(right);
    assertThat(copied.body()).doesNotContain(leftWith(order));
  }

  /** C3: one email, with the right number, the courier and the right link, and never the wrong number. */
  @Test
  void theShopperGetsOneEmailWithTheRightLink() {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    UUID made = correcting.correctionsOf(order).getFirst();
    OutgoingEmail email = correcting.emailOf(made);
    String courier = correcting.shipping.nameOf(correcting.courier);
    assertThat(email.to().value())
        .isEqualTo(
            database.queryForObject(
                "SELECT email FROM identity.users WHERE id = ?", String.class, shopper.person().id()));
    assertThat(email.subject()).isEqualTo("The right tracking number of your order " + order.number());
    assertThat(email.text())
        .contains(
            "The tracking number in our earlier email about your order " + order.number() + " was wrong.",
            "The right tracking number is " + right + ", with " + courier + ".",
            linkOf(right))
        .doesNotContain(leftWith(order));
    assertThat(email.html()).contains(linkOf(right)).doesNotContain(leftWith(order));
    assertThat(correcting.emailsOf(made)).isOne();
  }

  /**
   * C4: the same window pressed again, once after the other and then eight times at once with its key: one row, one
   * audit entry, one email, and every answer the same.
   */
  @Test
  void theSameWindowPressedAgainIsTheSameCorrection() throws Exception {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    UUID key = UUID.randomUUID();
    JsonNode first = assertCorrected(correcting.correct(order, leftWith(order), right, key), order, "SALE", right);

    assertThat(assertCorrected(correcting.correct(order, leftWith(order), right, key), order, "SALE", right))
        .isEqualTo(first);
    List<Answer> answers = atOnce(8, () -> correcting.correct(order, leftWith(order), right, key));

    assertThat(answers)
        .allSatisfy(answer -> assertThat(assertCorrected(answer, order, "SALE", right)).isEqualTo(first));
    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections()).hasSize(1);
    assertThat(facts.shipped()).hasSize(1);
    assertThat(facts.entries()).isOne();
    assertThat(facts.emails()).isOne();
  }

  /**
   * C5: a second window, with another key and the same right number, finds it done: it answers with the first
   * correction, and nothing more is written or sent. Eight such windows at once write one correction.
   */
  @Test
  void aSecondWindowWithTheSameNumberFindsItDone() throws Exception {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();

    List<Answer> answers = atOnce(8, () -> correcting.correct(order, leftWith(order), right, UUID.randomUUID()));

    assertThat(answers).allSatisfy(answer -> assertCorrected(answer, order, "SALE", right));
    assertThat(answers.stream().map(TrackingCorrectionTest::momentOf).distinct()).hasSize(1);
    JsonNode later =
        assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);
    assertThat(later.required("correctedAt").asString()).isEqualTo(momentOf(answers.getFirst()));
    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections()).hasSize(1);
    assertThat(facts.entries()).isOne();
    assertThat(facts.emails()).isOne();
  }

  /** C6: the history of changes holds one entry, with the admin, the order's number and both numbers. */
  @Test
  void theHistoryOfChangesKeepsBothNumbers() {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    assertThat(correcting.entriesOf(order, 1))
        .containsExactly("ADMIN " + correcting.admin.id() + " 1 TRACKING_NUMBER " + leftWith(order) + " " + right);
  }

  /**
   * C7: an order delivered, one whose parcel came back, one packed and one confirmed, each as the page showed it, are
   * refused with nothing written, and the admin's page offers no correction of them.
   */
  @Test
  void aParcelThatIsNotOnItsWayKeepsItsNumber() {
    Placed delivered = correcting.shipped(shopper);
    assertDelivered(correcting.delivering.deliver(delivered, UUID.randomUUID()), delivered);
    Placed back = correcting.shipped(shopper);
    String backKey = UUID.randomUUID().toString();
    SendingBack.assertSentBack(
        SendingBack.sendBack(correcting.admin, back.number(), "SHIPPED", List.of(1), null, backKey), back);
    Placed packed = correcting.shipping.packedInCash(shopper);
    Placed confirmed = correcting.cancelling.inCash(shopper);
    correcting.cancelling.paying.awaitListeners();

    for (var refused :
        List.of(
            Map.entry(delivered, "DELIVERED"),
            Map.entry(back, "RTO"),
            Map.entry(packed, "PACKED"),
            Map.entry(confirmed, "CONFIRMED"))) {
      Placed order = refused.getKey();
      String key = UUID.randomUUID().toString();
      assertRefused(
          Correcting.correct(correcting.admin, order.number(), refused.getValue(), leftWith(order), "AWB-RIGHT", key),
          409,
          "tracking_not_correctable");
      assertThat(correcting.factsOf(order).corrections()).as(refused.getValue()).isEmpty();
      assertThat(correcting.adminRead(order).required("correctableParcel").isNull()).as(refused.getValue()).isTrue();
    }
    assertThat(correcting.factsOf(delivered).parcels()).containsExactly(leftWith(delivered) + " DELIVERED");
  }

  /** C8: a parcel delivered after the page was read: the page's SHIPPED is out of date, and nothing is written. */
  @Test
  void aParcelDeliveredSinceThePageWasReadIsRefused() {
    Placed order = correcting.shipped(shopper);
    assertDelivered(correcting.delivering.deliver(order, UUID.randomUUID()), order);

    assertRefused(
        correcting.correct(order, leftWith(order), "AWB-RIGHT-" + order.number(), UUID.randomUUID()),
        409,
        "order_status_changed");
    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections()).isEmpty();
    assertThat(facts.shipped()).isEmpty();
    assertThat(facts.entries()).isZero();
  }

  /**
   * C9: a correction of the correction starts from the number now: two rows, positions 1 and 2, two emails, the second
   * with the third number, and the page shows the third.
   */
  @Test
  void aCorrectionOfACorrectionStartsFromTheNumberNow() {
    Placed order = correcting.shipped(shopper);
    String second = "AWB-SECOND-" + order.number();
    String third = "AWB-THIRD-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), second, UUID.randomUUID()), order, "SALE", second);
    correcting.cancelling.paying.awaitListeners();

    assertCorrected(correcting.correct(order, second, third, UUID.randomUUID()), order, "SALE", third);

    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections())
        .containsExactly(
            "SALE 1 " + leftWith(order) + " " + second + " " + correcting.admin.id(),
            "SALE 2 " + second + " " + third + " " + correcting.admin.id());
    assertThat(facts.shipped()).containsExactly("1 " + leftWith(order) + " " + second, "2 " + second + " " + third);
    assertThat(facts.emails()).isEqualTo(2);
    List<UUID> made = correcting.correctionsOf(order);
    assertThat(correcting.emailOf(made.getLast()).text()).contains(third).doesNotContain(second, leftWith(order));
    assertThat(correcting.adminRead(order).required("shipment").required("trackingNumber").asString()).isEqualTo(third);
    assertThat(correcting.entriesOf(order, 2)).hasSize(2);
  }

  /**
   * C10: two admins with two right numbers at once: one is written, and the other hears that the number changed,
   * over many rounds.
   */
  @Test
  void twoAdminsWithTwoNumbersAtOnceWriteOne() throws Exception {
    for (int round = 0; round < 3; round++) {
      // A shopper of their own each round: one shopper may have only so many open orders in cash.
      Placed order = correcting.shipped(correcting.cancelling.shopper());
      String wrong = leftWith(order);
      List<Callable<Answer>> presses =
          List.of(
              () -> correcting.correct(order, wrong, "AWB-ONE-" + order.number(), UUID.randomUUID()),
              () -> correcting.correct(order, wrong, "AWB-TWO-" + order.number(), UUID.randomUUID()));

      List<Answer> answers = atOnce(presses);

      assertThat(answers.stream().map(Answer::status)).containsExactlyInAnyOrder(200, 409);
      Answer refused = answers.stream().filter(answer -> answer.status() == 409).findFirst().orElseThrow();
      assertThat(refused.code()).isEqualTo("tracking_number_changed");
      Answer written = answers.stream().filter(answer -> answer.status() == 200).findFirst().orElseThrow();
      String won = JSON.readTree(written.body()).required("shipment").required("trackingNumber").asString();
      Facts facts = correcting.factsOf(order);
      assertThat(facts.corrections()).containsExactly("SALE 1 " + wrong + " " + won + " " + correcting.admin.id());
      assertThat(facts.emails()).isOne();
      assertThat(correcting.adminRead(order).required("shipment").required("trackingNumber").asString()).isEqualTo(won);
    }
  }

  /** C11: the key of one correction sent again with another number, or for another order, writes nothing. */
  @Test
  void aKeyOfAnotherCorrectionIsRefused() {
    Placed order = correcting.shipped(shopper);
    Placed other = correcting.shipped(shopper);
    UUID key = UUID.randomUUID();
    String right = "AWB-RIGHT-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), right, key), order, "SALE", right);

    assertRefused(correcting.correct(order, leftWith(order), right + "-X", key), 400, "correction_key_reused");
    assertRefused(
        correcting.correct(other, leftWith(other), "AWB-RIGHT-" + other.number(), key), 400, "correction_key_reused");

    assertThat(correcting.factsOf(order).corrections()).hasSize(1);
    assertThat(correcting.factsOf(other).corrections()).isEmpty();
  }

  /**
   * C12: refusals before anything is read: the number that the page showed, a number that is empty, too long or only
   * spaces, a status that is missing, an order that does not exist, a shopper and a visitor.
   */
  @Test
  void whatIsRefusedBeforeAnythingIsRead() {
    Placed order = correcting.shipped(shopper);
    String wrong = leftWith(order);
    String key = UUID.randomUUID().toString();
    var admin = correcting.admin;

    assertRefused(correcting.correct(order, wrong, wrong, UUID.randomUUID()), 400, "tracking_number_unchanged");
    assertRefused(
        correcting.correct(order, wrong, "  " + wrong + "  ", UUID.randomUUID()), 400, "tracking_number_unchanged");
    assertRefused(correcting.correct(order, wrong, "A".repeat(41), UUID.randomUUID()), 400, "validation_failed");
    assertRefused(correcting.correct(order, wrong, "   ", UUID.randomUUID()), 400, "validation_failed");
    assertRefused(Correcting.correct(admin, order.number(), "SHIPPED", wrong, null, key), 400, "validation_failed");
    assertRefused(Correcting.correct(admin, order.number(), "SHIPPED", null, "AWB-1", key), 400, "validation_failed");
    assertRefused(Correcting.correct(admin, order.number(), null, wrong, "AWB-1", key), 400, "validation_failed");
    assertRefused(Correcting.correct(admin, "PK0000-00000", "SHIPPED", wrong, "AWB-1", key), 404, "order_not_found");
    assertThat(Correcting.correct(shopper.person(), order.number(), "SHIPPED", wrong, "AWB-1", key).status())
        .isEqualTo(403);
    Answer visitor =
        new Browser(port)
            .postOnce(
                "/api/v1/admin/orders/" + order.number() + "/tracking-number",
                key,
                Map.of("from", "SHIPPED", "was", wrong, "trackingNumber", "AWB-1"));
    assertRefused(visitor, 401, "unauthenticated");

    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections()).isEmpty();
    assertThat(facts.entries()).isZero();
    assertThat(facts.emails()).isZero();
  }

  /** C13: a courier hidden after the parcel left still carries it, and its number is corrected. */
  @Test
  void aCourierHiddenSinceStillCarriesTheParcel() {
    Placed order = correcting.shipped(shopper);
    correcting.shipping.hide(correcting.courier);
    String right = "AWB-RIGHT-" + order.number();

    JsonNode answer =
        assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    assertThat(answer.required("shipment").required("courier").asString())
        .isEqualTo(correcting.shipping.nameOf(correcting.courier));
  }

  /** C14: a courier without a tracking page: the answer and the email have the number and no link. */
  @Test
  void aCourierWithoutATrackingPageGivesNoLink() {
    String plain = correcting.shipping.courier(null);
    Placed order = correcting.shipping.packedInCash(shopper);
    Shipping.assertShipped(correcting.shipping.ship(order, plain, leftWith(order), UUID.randomUUID()), order);
    correcting.cancelling.paying.awaitListeners();
    String right = "TP RIGHT " + order.number();

    JsonNode answer =
        assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    assertThat(answer.required("shipment").required("trackingLink").isNull()).isTrue();
    OutgoingEmail email = correcting.emailOf(correcting.correctionsOf(order).getFirst());
    assertThat(email.text())
        .contains("Ask " + correcting.shipping.nameOf(plain) + " with this number where your parcel is.")
        .doesNotContain("Follow your parcel");
  }

  /**
   * R1: the replacement's parcel on its way is corrected, and only it: the sale's keeps its number, and the email says
   * "your replacement".
   */
  @Test
  void theReplacementsParcelIsCorrectedAlone() {
    Placed order = correcting.replacements.dueInCash(shopper);
    correcting.replacements.shipped(order);
    String right = "AGAIN-RIGHT-" + order.number();

    JsonNode answer =
        assertCorrected(
            correcting.correctReplacement(order, replacementLeftWith(order), right, UUID.randomUUID()),
            order,
            "REPLACEMENT",
            right);

    assertThat(answer.required("shipment").required("trackingLink").asString()).isEqualTo(linkOf(right));
    JsonNode read = correcting.adminRead(order);
    assertThat(read.required("correctableParcel").asString()).isEqualTo("REPLACEMENT");
    assertThat(read.required("replacementShipment").required("trackingNumber").asString()).isEqualTo(right);
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo(leftWith(order));
    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections())
        .containsExactly("REPLACEMENT 1 " + replacementLeftWith(order) + " " + right + " " + correcting.admin.id());
    assertThat(facts.shipped()).containsExactly("1 " + replacementLeftWith(order) + " " + right);
    OutgoingEmail email = correcting.emailOf(correcting.correctionsOf(order).getFirst());
    assertThat(email.subject()).isEqualTo("The right tracking number of your replacement for order " + order.number());
    assertThat(email.text()).contains(right).doesNotContain(replacementLeftWith(order));
    JsonNode page = ShippingReplacements.shopperRead(shopper, order);
    assertThat(page.required("replacementShipment").required("trackingNumber").asString()).isEqualTo(right);
    // The sale's parcel was delivered, so SHIPPED is out of date.
    assertRefused(correcting.correct(order, leftWith(order), "AWB-X", UUID.randomUUID()), 409, "order_status_changed");
  }

  /**
   * R2: the ship press of the sale, and of the replacement, sent again with its key after a correction, still finds the
   * same parcel: it keeps the number that it left with.
   */
  @Test
  void aShipPressSentAgainAfterACorrectionFindsTheSameParcel() {
    Placed order = correcting.shipping.packedInCash(shopper);
    UUID shipKey = UUID.randomUUID();
    Shipping.assertShipped(correcting.shipping.ship(order, correcting.courier, leftWith(order), shipKey), order);
    correcting.cancelling.paying.awaitListeners();
    String right = "AWB-RIGHT-" + order.number();
    assertCorrected(correcting.correct(order, leftWith(order), right, UUID.randomUUID()), order, "SALE", right);

    Answer again = correcting.shipping.ship(order, correcting.courier, leftWith(order), shipKey);

    assertThat(again.status()).as(again.body()).isEqualTo(200);
    assertThat(JSON.readTree(again.body()).required("shipment").required("trackingNumber").asString()).isEqualTo(right);
    assertThat(correcting.factsOf(order).parcels()).containsExactly(leftWith(order) + " IN_TRANSIT");

    Placed replaced = correcting.replacements.dueInCash(shopper);
    UUID replacementKey = UUID.randomUUID();
    ShippingReplacements.assertShipped(
        correcting.replacements.ship(replaced, replacementLeftWith(replaced), replacementKey), replaced);
    correcting.cancelling.paying.awaitListeners();
    String rightAgain = "AGAIN-RIGHT-" + replaced.number();
    assertCorrected(
        correcting.correctReplacement(replaced, replacementLeftWith(replaced), rightAgain, UUID.randomUUID()),
        replaced,
        "REPLACEMENT",
        rightAgain);

    Answer replacementAgain = correcting.replacements.ship(replaced, replacementLeftWith(replaced), replacementKey);

    assertThat(replacementAgain.status()).as(replacementAgain.body()).isEqualTo(200);
    assertThat(JSON.readTree(replacementAgain.body()).required("shipment").required("trackingNumber").asString())
        .isEqualTo(rightAgain);
  }

  /** R3: once the replacement was delivered, it keeps its number. */
  @Test
  void aDeliveredReplacementKeepsItsNumber() {
    Placed order = correcting.replacements.dueInCash(shopper);
    correcting.replacements.shipped(order);
    ShippingReplacements.assertDelivered(correcting.replacements.deliver(order, UUID.randomUUID()), order);

    String key = UUID.randomUUID().toString();
    assertRefused(
        Correcting.correct(correcting.admin, order.number(), "REPLACED", replacementLeftWith(order), "AGAIN-X", key),
        409,
        "tracking_not_correctable");
    assertRefused(
        correcting.correctReplacement(order, replacementLeftWith(order), "AGAIN-X", UUID.randomUUID()),
        409,
        "order_status_changed");
    assertThat(correcting.adminRead(order).required("correctableParcel").isNull()).isTrue();
    assertThat(correcting.factsOf(order).corrections()).isEmpty();
  }

  // Helpers.

  private static String momentOf(Answer answer) {
    return JSON.readTree(answer.body()).required("correctedAt").asString();
  }

  private static List<Answer> atOnce(int presses, Callable<Answer> press) throws Exception {
    return atOnce(IntStream.range(0, presses).mapToObj(each -> press).toList());
  }

  private static List<Answer> atOnce(List<Callable<Answer>> presses) throws Exception {
    try (ExecutorService pool = Executors.newFixedThreadPool(presses.size())) {
      List<Future<Answer>> started = pool.invokeAll(presses);
      var answers = new ArrayList<Answer>();
      for (Future<Answer> answer : started) {
        answers.add(answer.get());
      }
      return answers;
    }
  }
}
