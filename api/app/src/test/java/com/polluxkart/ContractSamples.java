package com.polluxkart;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.notification.api.EmailedOrder;
import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.notification.api.OrderReturnedEmail;
import com.polluxkart.notification.api.OrderSentBackEmail;
import com.polluxkart.notification.api.OrderShippedEmail;
import com.polluxkart.notification.api.ReplacementShippedEmail;
import com.polluxkart.notification.api.TrackingNumberCorrectedEmail;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyOutcome;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.promotion.api.Redemption;
import com.polluxkart.promotion.api.RedemptionOutcome;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Shipment;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Values to send through a contract. They are built from the types alone, with every field filled and no
 * two values alike, so a lost field or a changed order is noticed.
 *
 * <p>A record whose own rules refuse such a value needs a sample written by hand. Add it to {@link
 * #forTheRealServices()}.
 */
final class ContractSamples {

  /** The record's own rules refused the value built for it. */
  static final class Refused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Refused(Class<?> type, Throwable reason) {
      super("%s needs a sample in ContractSamples: %s".formatted(type.getSimpleName(), reason), reason);
    }
  }

  private final Map<Class<?>, List<Object>> written = new HashMap<>();
  private final Deque<Class<?>> beingBuilt = new ArrayDeque<>();
  private int count;

  static ContractSamples forTheRealServices() {
    return new ContractSamples()
        .with(new EmailAddress("priya@example.com"))
        .with(new Pincode("226001"))
        // Days only with IN_DAYS, and a place only for a known pincode, so one sample cannot fill every field.
        .with(
            new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4, true),
            new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, "Leh", IndianState.LADAKH, null, null, false),
            new DeliveryEstimate(DeliveryOutcome.NOT_DECIDED, "North Goa", IndianState.GOA, null, null, false),
            DeliveryEstimate.unknown())
        // A hold of 1 to 60 minutes, and each version once.
        .with(
            new ReserveStock(
                new UUID(1, 2),
                new OrderId(new UUID(3, 4)),
                List.of(
                    new ReserveStock.Line(new SkuId(new UUID(5, 6)), 2),
                    new ReserveStock.Line(new SkuId(new UUID(7, 8)), 1)),
                30))
        // Only a reservation that was made has an id and a hold, and only one out of stock names versions.
        .with(
            Reservation.reserved(
                new ReservationId(new UUID(9, 10)), Instant.parse("2026-12-21T10:30:00.123456Z")),
            Reservation.outOfStock(List.of(new SkuId(new UUID(11, 12)))))
        // A percent coupon has a percent and may have a maximum, a fixed one an amount and never a maximum.
        .with(
            new CouponTerms(CouponKind.PERCENT, 10, null, new Money(100_000), new Money(50_000)),
            new CouponTerms(CouponKind.FIXED, null, new Money(50_000), null, null))
        // Only a coupon that applies tells its terms.
        .with(
            CouponCheck.applies("SAVE10", new CouponTerms(CouponKind.PERCENT, 10, null, null, new Money(50_000))),
            CouponCheck.refused("OLD10", CouponOutcome.EXPIRED))
        // Only a captured payment says what was taken.
        .with(
            new VerifiedPayment(
                VerifyOutcome.CAPTURED,
                new PaymentCaptured(
                    new OrderId(new UUID(13, 14)),
                    new UUID(15, 16),
                    new Money(2_999_900),
                    Instant.parse("2026-12-23T10:30:00.123456Z"))),
            new VerifiedPayment(VerifyOutcome.NOT_GENUINE, null))
        .with(
            new MoneyOfOrder(
                MoneyOutcome.TAKEN,
                new PaymentCaptured(
                    new OrderId(new UUID(17, 18)),
                    new UUID(19, 20),
                    new Money(2_999_900),
                    Instant.parse("2026-12-24T10:30:00.123456Z")),
                2),
            new MoneyOfOrder(MoneyOutcome.NONE, null, 0))
        // Only a refusal has a reason, and never APPLIES.
        .with(Redemption.of(RedemptionOutcome.REDEEMED), Redemption.refused(CouponOutcome.USED_UP))
        // A refund has an end exactly when it ended, and Razorpay's id once Razorpay made it.
        .with(processedRefund(), requestedRefund())
        // Only an asked refund is named.
        .with(
            new RefundAnswer(RefundOutcome.ASKED, processedRefund()),
            new RefundAnswer(RefundOutcome.TOO_MUCH, null))
        // A cancel names its move and one of the three movers (#137).
        .with(
            new OrderCancelled(
                new OrderId(new UUID(21, 22)),
                "PK2612-00042",
                new UserId(new UUID(23, 24)),
                Instant.parse("2026-12-24T10:30:00.123456Z"),
                "CONFIRMED",
                new UUID(25, 26),
                "SHOPPER"),
            new OrderCancelled(
                new OrderId(new UUID(33, 34)),
                "PK2612-00044",
                new UserId(new UUID(35, 36)),
                Instant.parse("2026-12-25T10:32:00.123456Z"),
                "PACKED",
                new UUID(37, 38),
                "ADMIN"),
            new OrderCancelled(
                new OrderId(new UUID(27, 28)),
                "PK2612-00043",
                new UserId(new UUID(29, 30)),
                Instant.parse("2026-12-24T10:31:00.123456Z"),
                "PENDING_PAYMENT",
                new UUID(31, 32),
                "SYSTEM"))
        // Only a cancel of an order paid online names what goes back (#137), and only an admin's says why (#153).
        .with(
            new OrderCancelledEmail(
                "PK2612-00042", "/account/orders/PK2612-00042", OrderCancelledEmail.Paid.ONLINE, new Money(2_999_900)),
            new OrderCancelledEmail(
                "PK2612-00043", "/account/orders/PK2612-00043", OrderCancelledEmail.Paid.IN_CASH, null),
            new OrderCancelledEmail(
                "PK2612-00044",
                "/account/orders/PK2612-00044",
                OrderCancelledEmail.Paid.ONLINE,
                new Money(2_999_900),
                OrderCancelledEmail.Why.COULD_NOT_CONFIRM))
        // Only an order paid online names a refund, and never one of nothing (#152).
        .with(
            new OrderSentBackEmail(emailedOrder(), false, new Money(3_004_850)),
            new OrderSentBackEmail(emailedOrder(), true, null))
        // An order in cash always names the cash that goes back, and an order online a refund of something, or none
        // (#401).
        .with(
            new OrderReturnedEmail(emailedOrder(), false, new Money(3_004_850)),
            new OrderReturnedEmail(emailedOrder(), true, new Money(3_004_850)),
            new OrderReturnedEmail(emailedOrder(), false, null))
        // A parcel is delivered or comes back, never both, and is on its way until then (#150, #152).
        .with(
            parcel(Instant.parse("2026-12-26T09:00:00.123456Z"), null),
            parcel(null, Instant.parse("2026-12-27T09:00:00.654321Z")))
        // A tracking link is always https, and a courier without a tracking page has none (#149).
        .with(
            new OrderShippedEmail(
                emailedOrder(), "Swift Couriers", "AWB 123", "https://courier.example/track/AWB%20123", "PK/26-27/000123",
                true),
            new OrderShippedEmail(emailedOrder(), "Town Post", "TP-42", null, "PK/26-27/000124", false))
        // The same for the parcel of a replacement, which travels with its delivery challan (#435).
        .with(
            new ReplacementShippedEmail(
                emailedOrder(), "Swift Couriers", "AWB 456", "https://courier.example/track/AWB%20456", "DC/26-27/000001"),
            new ReplacementShippedEmail(emailedOrder(), "Town Post", "TP-43", null, "DC/26-27/000002"))
        // The same for the right number of a parcel on its way, of the sale or of the replacement (#453).
        .with(
            new TrackingNumberCorrectedEmail(
                emailedOrder(), "Swift Couriers", "AWB 457", "https://courier.example/track/AWB%20457", false),
            new TrackingNumberCorrectedEmail(emailedOrder(), "Town Post", "TP-44", null, true))
        // Every amount adds up, inside one state and between two, and only goods have a product (#155).
        .with(cable(), deliveryFee())
        .with(
            invoiced(
                IndianState.UTTAR_PRADESH, List.of(cable(), deliveryFee()), 10_000, 94_800, 80_339, 7_231, 7_230, 0),
            invoiced(IndianState.KARNATAKA, List.of(cableToKarnataka()), 0, 99_900, 84_661, 0, 0, 15_239));
  }

  /** A parcel of Swift Couriers, delivered or come back. */
  private static Shipment parcel(@Nullable Instant deliveredAt, @Nullable Instant sentBackAt) {
    return new Shipment(
        new UUID(41, 42),
        new OrderId(new UUID(43, 44)),
        new CourierId(new UUID(45, 46)),
        "Swift Couriers",
        "AWB 123",
        "https://courier.example/track/AWB%20123",
        Instant.parse("2026-12-25T09:00:00.123456Z"),
        deliveredAt,
        sentBackAt);
  }

  /** An order as every email of it shows it, built from the types alone like any other sample. */
  private static EmailedOrder emailedOrder() {
    return (EmailedOrder) new ContractSamples().of(EmailedOrder.class).getFirst();
  }

  /** Rs 999 with 18% GST inside, less Rs 100. */
  private static IssueInvoice.Line cable() {
    return new IssueInvoice.Line(
        IssueInvoice.Kind.GOODS,
        new IssueInvoice.Product("USB-C cable", "Boat", "Black", "8544"),
        1800,
        new Money(99_900),
        1,
        new Money(99_900),
        new Money(10_000),
        new Money(76_186),
        new Money(6_857),
        new Money(6_857),
        Money.ZERO);
  }

  private static IssueInvoice.Line cableToKarnataka() {
    return new IssueInvoice.Line(
        IssueInvoice.Kind.GOODS,
        new IssueInvoice.Product("USB-C cable", "Boat", "Black", "8544"),
        1800,
        new Money(99_900),
        1,
        new Money(99_900),
        Money.ZERO,
        new Money(84_661),
        Money.ZERO,
        Money.ZERO,
        new Money(15_239));
  }

  private static IssueInvoice.Line deliveryFee() {
    return new IssueInvoice.Line(
        IssueInvoice.Kind.DELIVERY_FEE,
        null,
        1800,
        new Money(4_900),
        1,
        new Money(4_900),
        Money.ZERO,
        new Money(4_153),
        new Money(374),
        new Money(373),
        Money.ZERO);
  }

  private static IssueInvoice invoiced(
      IndianState place,
      List<IssueInvoice.Line> lines,
      long discount,
      long total,
      long taxable,
      long cgst,
      long sgst,
      long igst) {
    return new IssueInvoice(
        new OrderId(new UUID(33, 34)),
        "PK2612-00042",
        Instant.parse("2026-12-24T10:30:00.123456Z"),
        IssueInvoice.Payment.ONLINE,
        new IssueInvoice.Buyer("Priya Sharma", "Flat 4B", "Baner Road", "Somewhere", place, "226001"),
        IndianState.UTTAR_PRADESH,
        place,
        lines,
        new Money(discount),
        new Money(total),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  private static SavedRefund processedRefund() {
    return new SavedRefund(
        new UUID(21, 22),
        new OrderId(new UUID(23, 24)),
        new UUID(25, 26),
        2,
        new Money(1_999_900),
        RefundReason.PAID_TWICE,
        RefundStatus.PROCESSED,
        Instant.parse("2026-12-24T10:30:00.123456Z"),
        "rfnd_Qs9vE2kXb1T0aZ",
        Instant.parse("2026-12-24T10:31:00.654321Z"));
  }

  private static SavedRefund requestedRefund() {
    return new SavedRefund(
        new UUID(27, 28),
        new OrderId(new UUID(29, 30)),
        new UUID(31, 32),
        1,
        new Money(49_900),
        RefundReason.CANCELLED,
        RefundStatus.REQUESTED,
        Instant.parse("2026-12-24T11:30:00.123456Z"),
        null,
        null);
  }

  /** Several samples of one record are for a record whose fields are never all filled at once. */
  ContractSamples with(Record... samplesOfOneRecord) {
    written.put(samplesOfOneRecord[0].getClass(), List.of((Object[]) samplesOfOneRecord));
    return this;
  }

  /** Every sample of a type. {@link ContractCheck} has already refused the types not handled here. */
  List<Object> of(Type type) {
    if (type instanceof ParameterizedType generic) {
      Type[] of = generic.getActualTypeArguments();
      return List.of(generic.getRawType() == List.class ? listOf(of[0]) : mapOf(of[1]));
    }
    var simple = (Class<?>) type;
    if (written.containsKey(simple)) {
      return written.get(simple);
    }
    if (simple.isEnum()) {
      return List.of(simple.getEnumConstants());
    }
    if (simple.isRecord()) {
      // A record may contain itself. One level down is enough to prove that it crosses.
      return Collections.frequency(beingBuilt, simple) == 2 ? List.of() : List.of(build(simple));
    }
    return List.of(simpleValue(simple, ++count));
  }

  private static Object simpleValue(Class<?> type, int number) {
    if (type == String.class) {
      return "text-" + number;
    } else if (type == boolean.class || type == Boolean.class) {
      return true;
    } else if (type == int.class || type == Integer.class) {
      return number;
    } else if (type == long.class || type == Long.class) {
      return (long) number;
    } else if (type == Instant.class) {
      return Instant.parse("2026-01-01T00:00:00.123456789Z").plusSeconds(number);
    } else if (type == LocalDate.class) {
      return LocalDate.of(2026, 1, 1).plusDays(number);
    } else if (type == UUID.class) {
      return new UUID(number, number);
    }
    throw new IllegalArgumentException("no sample for " + type);
  }

  private List<Object> listOf(Type element) {
    var values = new ArrayList<>(of(element));
    values.addAll(of(element));
    return values;
  }

  private Map<String, Object> mapOf(Type element) {
    var values = new LinkedHashMap<String, Object>();
    for (Object value : listOf(element)) {
      values.put("key-" + ++count, value);
    }
    return values;
  }

  private Object build(Class<?> type) {
    RecordComponent[] components = type.getRecordComponents();
    beingBuilt.push(type);
    try {
      Object[] values =
          Arrays.stream(components)
              .map(component -> of(component.getGenericType()))
              .map(samples -> samples.isEmpty() ? null : samples.getFirst())
              .toArray();
      var constructor =
          type.getDeclaredConstructor(
              Arrays.stream(components).map(RecordComponent::getType).toArray(Class[]::new));
      constructor.setAccessible(true);
      return constructor.newInstance(values);
    } catch (InvocationTargetException e) {
      throw new Refused(type, e.getCause());
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("cannot build " + type, e);
    } finally {
      beingBuilt.pop();
    }
  }
}
