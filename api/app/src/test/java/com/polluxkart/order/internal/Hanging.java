package com.polluxkart.order.internal;

import com.polluxkart.Logs;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.Reconciling;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/**
 * Orders whose payment hangs, for the tests of payment's job {@code payment_reconciliation} (#143): an order that
 * waits, its first attempt at the stand-in, and one payment there that nobody reported to the shop. The ids are those
 * of docs/design/test/issue-143-payment-reconciliation.md.
 */
final class Hanging {

  /** Written out, not taken from the job, so that a change of it fails here. */
  static final Duration AGAIN = Duration.ofMinutes(15);

  /** How long after its newest payment an attempt is watched: Razorpay's 3 days and one more. */
  static final Duration WATCH = Duration.ofDays(4);

  private Hanging() {}

  /**
   * @param payment the payment at the stand-in
   * @param started when the attempt began, as the shop wrote it
   * @param created when the stand-in created the payment, to the second
   */
  record Paid(Placed order, String razorpayOrder, String payment, Instant started, Instant created) {

    /** The first run that watches the attempt. */
    Instant watchedFrom() {
      return started.plus(Reconciling.WATCH_FROM).plus(Reconciling.A_SECOND);
    }

    /** The last moment of its watch: 4 days after the payment, or after the start when that is later. */
    Instant end() {
      return (created.isAfter(started) ? created : started).plus(WATCH);
    }
  }

  /** An order of this shopper that waits, paid at the stand-in with this outcome, and nobody told. */
  static Paid paidWith(Paying paying, Reconciling reconciling, Person shopper, String outcome) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    String payment =
        RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", outcome)).required("payment").required("id").asString();
    return new Paid(
        order, razorpayOrder, payment, reconciling.startOf(razorpayOrder), Reconciling.createdAtOf(payment));
  }

  /** The lines of this event that name this order. */
  static List<JsonNode> linesOf(CapturedOutput output, String event, Placed order) {
    String id = order.id().value().toString();
    return Logs.withEvent(output, event).stream()
        .filter(line -> line.path("orderId").asString("").equals(id))
        .toList();
  }

  /** The lines that the job writes of a whole run, which name nobody. */
  static String runLines(CapturedOutput output) {
    StringBuilder all = new StringBuilder();
    for (String event : List.of("payments_reconciled", "payments_stuck")) {
      Logs.withEvent(output, event).forEach(line -> all.append(line).append('\n'));
    }
    return all.toString();
  }
}
