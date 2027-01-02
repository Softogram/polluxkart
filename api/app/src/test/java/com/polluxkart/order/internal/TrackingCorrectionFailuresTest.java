package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Correcting.assertCorrected;
import static com.polluxkart.order.internal.Correcting.leftWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Correcting.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * What a correction of a tracking number does when a step after it fails or comes late (#453): the correction is kept,
 * and what follows it, shipping told and the shopper's email, happens once. The ids are those of
 * docs/design/test/issue-453-correct-tracking-number.md.
 */
@IntegrationTest
class TrackingCorrectionFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Correcting correcting;
  private Shopper shopper;
  private UserId admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    correcting = new Correcting(shop, people, port);
    shopper = correcting.cancelling.shopper();
    admin = new UserId(correcting.admin.id());
  }

  @AfterEach
  void asANewShopHasIt() {
    correcting.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * F1: shipping fails at the press, after the correction was written: the press fails, the correction stays, the
   * listener then tells shipping and sends one email, and the same window answers with the correction and writes
   * nothing more.
   */
  @Test
  void shippingThatFailsAtThePressIsToldByTheListener() {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    UUID key = UUID.randomUUID();
    ShippingApi away = away(shop.getBean(ShippingApi.class), "correctTrackingNumber");

    assertThatThrownBy(
            () ->
                correcting(away, shop)
                    .correct(admin, order.number(), OrderStatus.SHIPPED, leftWith(order), right, key))
        .isInstanceOf(DataAccessResourceFailureException.class);

    Facts facts = correcting.factsOf(order);
    assertThat(facts.corrections()).hasSize(1);
    assertThat(facts.shipped()).as("told by the listener").containsExactly("1 " + leftWith(order) + " " + right);
    assertThat(facts.entries()).isOne();
    assertThat(facts.emails()).isOne();
    assertThat(correcting.adminRead(order).required("shipment").required("trackingNumber").asString())
        .isEqualTo(right);

    assertCorrected(correcting.correct(order, leftWith(order), right, key), order, "SALE", right);
    assertThat(correcting.factsOf(order)).isEqualTo(facts);
  }

  /**
   * F3: the listener of an older correction that runs after a newer one was written sends no email, and the newer
   * one's sends one with the newest number. Each still tells shipping of every correction, in order.
   */
  @Test
  void anOlderCorrectionsEmailIsSkippedOnceANewerOneExists() {
    Placed order = correcting.shipped(shopper);
    String second = "AWB-SECOND-" + order.number();
    String third = "AWB-THIRD-" + order.number();
    // No event reaches a listener, so each runs only when the test calls it.
    AdminTrackingCorrections quiet = correcting(shop.getBean(ShippingApi.class), event -> {});
    quiet.correct(admin, order.number(), OrderStatus.SHIPPED, leftWith(order), second, UUID.randomUUID());
    quiet.correct(admin, order.number(), OrderStatus.SHIPPED, second, third, UUID.randomUUID());
    List<UUID> made = correcting.correctionsOf(order);
    // Its own, not the shop's, which runs each call later, in a thread of its own.
    var listener =
        new CorrectedTrackingNumbers(
            shop.getBean(OrderBook.class),
            shop.getBean(TrackingCorrections.class),
            quiet,
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class));

    listener.tell(new TrackingNumberCorrected(order.id(), made.getFirst()));

    assertThat(correcting.emailsOf(made.getFirst())).isZero();
    assertThat(correcting.emailsOf(made.getLast())).isZero();

    listener.tell(new TrackingNumberCorrected(order.id(), made.getLast()));
    listener.tellShipping(new TrackingNumberCorrected(order.id(), made.getFirst()));

    assertThat(correcting.emailsOf(made.getFirst())).isZero();
    assertThat(correcting.emailsOf(made.getLast())).isOne();
    assertThat(correcting.emailOf(made.getLast()).text()).contains(third).doesNotContain(second);
    assertThat(correcting.factsOf(order).shipped())
        .containsExactly("1 " + leftWith(order) + " " + second, "2 " + second + " " + third);
  }

  /**
   * F4: shipping fails at the press, and no email is sent, as for a shopper who deleted the account: the listener of
   * shipping alone brings the parcel up to date, and sends nothing.
   */
  @Test
  void theListenerOfShippingAloneBringsTheParcelUpToDate() {
    Placed order = correcting.shipped(shopper);
    String right = "AWB-RIGHT-" + order.number();
    // No event reaches a listener, so the one of shipping runs only when the test calls it.
    AdminTrackingCorrections failing =
        correcting(away(shop.getBean(ShippingApi.class), "correctTrackingNumber"), event -> {});
    assertThatThrownBy(
            () ->
                failing.correct(
                    admin, order.number(), OrderStatus.SHIPPED, leftWith(order), right, UUID.randomUUID()))
        .isInstanceOf(DataAccessResourceFailureException.class);
    List<UUID> made = correcting.correctionsOf(order);
    assertThat(correcting.factsOf(order).shipped()).as("not told yet").isEmpty();

    new CorrectedTrackingNumbers(
            shop.getBean(OrderBook.class),
            shop.getBean(TrackingCorrections.class),
            shop.getBean(AdminTrackingCorrections.class),
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class))
        .tellShipping(new TrackingNumberCorrected(order.id(), made.getFirst()));

    assertThat(correcting.factsOf(order).shipped()).containsExactly("1 " + leftWith(order) + " " + right);
    assertThat(correcting.adminRead(order).required("shipment").required("trackingNumber").asString())
        .isEqualTo(right);
    assertThat(correcting.emailsOf(made.getFirst())).isZero();
  }

  // Helpers.

  /** The admin's action of corrections, as the shop builds it, with this shipping and this publisher of events. */
  private AdminTrackingCorrections correcting(ShippingApi shipping, ApplicationEventPublisher events) {
    return new AdminTrackingCorrections(
        shop.getBean(OrderBook.class),
        shop.getBean(StatusHistory.class),
        shop.getBean(ShipRequests.class),
        shop.getBean(ReplacementShipRequests.class),
        shop.getBean(TrackingCorrections.class),
        shipping,
        events,
        shop.getBean(Clock.class),
        shop.getBean(PlatformTransactionManager.class));
  }

  /** Shipping, but for the one method, which fails as if the database went away. */
  private static ShippingApi away(ShippingApi real, String failing) {
    return (ShippingApi)
        Proxy.newProxyInstance(
            ShippingApi.class.getClassLoader(),
            new Class<?>[] {ShippingApi.class},
            (self, method, arguments) -> {
              if (method.getName().equals(failing)) {
                throw new DataAccessResourceFailureException("the database went away");
              }
              try {
                return method.invoke(real, arguments);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }
}
