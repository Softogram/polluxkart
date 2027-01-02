package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.AccountDeletedEmail;
import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.DataExportedEmail;
import com.polluxkart.notification.api.EmailedOrder;
import com.polluxkart.notification.api.LatePaymentEmail;
import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.notification.api.OrderPlacedEmail;
import com.polluxkart.notification.api.OrderDeliveredEmail;
import com.polluxkart.notification.api.OrderReturnDeclinedEmail;
import com.polluxkart.notification.api.OrderReturnRequestedEmail;
import com.polluxkart.notification.api.CashPaidBackEmail;
import com.polluxkart.notification.api.OrderReturnedEmail;
import com.polluxkart.notification.api.OrderSentBackEmail;
import com.polluxkart.notification.api.OrderShippedEmail;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.PaymentConfirmedEmail;
import com.polluxkart.notification.api.PaymentRanOutEmail;
import com.polluxkart.notification.api.RefundProcessedEmail;
import com.polluxkart.notification.api.ReplacedEmail;
import com.polluxkart.notification.api.ReplacementDueEmail;
import com.polluxkart.notification.api.ReplacementShippedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.notification.api.TrackingNumberCorrectedEmail;
import com.polluxkart.notification.internal.transport.EmailLogo;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OurShop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class EmailTemplatesTest {

  private static final Path FILES = Path.of("src/main/resources/email");
  private static final EmailAddress PRIYA = new EmailAddress("priya@example.com");
  private static final Instant UNTIL = Instant.parse("2026-12-21T18:45:00Z");
  private static final Path PREVIEWS = Path.of("target/emails");
  /** The courier's page of a parcel (#149): the one link of an email that leads away from the shop. */
  private static final String TRACKING_LINK = "https://courier.example/track/AWB%20123";

  private static final Map<String, Record> EXAMPLES =
      Map.ofEntries(
          Map.entry("confirm-address", new ConfirmAddressEmail("/verify-email#a1", UNTIL)),
          Map.entry("already-registered", new AlreadyRegisteredEmail()),
          Map.entry("reset-password", new ResetPasswordEmail("/reset-password#a1", UNTIL)),
          Map.entry("password-changed", new PasswordChangedEmail(UNTIL)),
          Map.entry("authenticator-set-up", new AuthenticatorSetUpEmail(UNTIL)),
          Map.entry("data-exported", new DataExportedEmail(UNTIL)),
          Map.entry("account-deleted", new AccountDeletedEmail(UNTIL)),
          Map.entry("order-placed", new OrderPlacedEmail(cashOrder())),
          Map.entry("payment-confirmed", new PaymentConfirmedEmail(toKerala(), false)),
          Map.entry("payment-ran-out", new PaymentRanOutEmail("PK2612-00045", "/account/orders/PK2612-00045")),
          Map.entry(
              "refund-processed",
              new RefundProcessedEmail("PK2612-00046", "/account/orders/PK2612-00046", new Money(6004750))),
          Map.entry("order-cancelled", cancelled(OrderCancelledEmail.Paid.ONLINE, new Money(6004750))),
          Map.entry("late-payment", late(LatePaymentEmail.Why.OUT_OF_STOCK)),
          Map.entry(
              "order-shipped",
              new OrderShippedEmail(toKerala(), "Swift Couriers", "AWB 123", TRACKING_LINK, "PK/26-27/000123", false)),
          Map.entry("order-delivered", new OrderDeliveredEmail(cashOrder(), LocalDate.parse("2026-12-27"))),
          Map.entry("order-sent-back", new OrderSentBackEmail(toKerala(), false, new Money(3_004_850))),
          Map.entry(
              "order-return-requested", new OrderReturnRequestedEmail(cashOrder(), OrderReturnRequestedEmail.Why.DAMAGED)),
          Map.entry(
              "order-return-declined",
              new OrderReturnDeclinedEmail(toKerala(), "The seal is broken and the screen has a deep scratch.")),
          Map.entry("order-returned", new OrderReturnedEmail(toKerala(), false, new Money(3_004_850))),
          Map.entry(
              "cash-paid-back",
              new CashPaidBackEmail(
                  "PK2612-00048",
                  "/account/orders/PK2612-00048",
                  new Money(3_004_850),
                  CashPaidBackEmail.Way.UPI,
                  "412345678901")),
          Map.entry("replacement-due", new ReplacementDueEmail(cashOrder())),
          Map.entry(
              "replacement-shipped",
              new ReplacementShippedEmail(cashOrder(), "Swift Couriers", "AWB 456", TRACKING_LINK, "DC/26-27/000001")),
          Map.entry("replaced", new ReplacedEmail(cashOrder(), LocalDate.parse("2026-12-29"))),
          Map.entry(
              "tracking-number-corrected",
              new TrackingNumberCorrectedEmail(cashOrder(), "Swift Couriers", "AWB 457", TRACKING_LINK, false)));

  private final EmailTemplates templates =
      new EmailTemplates(new SiteSettings("https://shop.test"));

  @Test
  void theEmailThatConfirmsAnAddress() {
    var email =
        templates.fill(
            "confirm-address",
            PRIYA,
            new ConfirmAddressEmail("/verify-email#a1&x=2", UNTIL));

    assertThat(email.to()).isEqualTo(PRIYA);
    assertThat(email.subject()).isEqualTo("Confirm your email address for " + OurShop.NAME);
    // 18:45 in London is a quarter past midnight in India, on the next day.
    assertThat(email.text())
        .isEqualTo(
            """
            You are nearly done. Open this page and enter the password that you chose:

            https://shop.test/verify-email#a1&x=2

            The link works until 22 December 2026, 12:15 AM, Indian time.

            If you did not create an account at {shop}, ignore this email. No account is made without you.

            --\s
            {shop}
            We never ask for your password or a code, not by email and not by phone.
            """.replace("{shop}", OurShop.NAME));
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/verify-email#a1&amp;x=2\"")
        .contains("<span>22 December 2026, 12:15 AM</span>");
  }

  @Test
  void theEmailToSomebodyWhoHasAnAccountAlready() {
    var email = templates.fill("already-registered", PRIYA, new AlreadyRegisteredEmail());

    assertThat(email.subject()).isEqualTo("You already have a " + OurShop.NAME + " account");
    assertThat(email.text())
        .contains("so nothing was changed", "\nhttps://shop.test/login\n", "If it was not you")
        .contains("\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/login\"")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailThatLeadsToANewPassword() {
    var email =
        templates.fill("reset-password", PRIYA, new ResetPasswordEmail("/reset-password#a1", UNTIL));

    assertThat(email.subject()).isEqualTo("Choose a new password for " + OurShop.NAME);
    assertThat(email.text())
        .isEqualTo(
            """
            Somebody asked for a new password for your account at {shop}. If it was you, choose one here:

            https://shop.test/reset-password#a1

            The link works once, until 22 December 2026, 12:15 AM, Indian time.

            If it was not you, ignore this email. Your password stays as it is.

            --\s
            {shop}
            We never ask for your password or a code, not by email and not by phone.
            """.replace("{shop}", OurShop.NAME));
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/reset-password#a1\"")
        .contains("<span>22 December 2026, 12:15 AM</span>");
  }

  @Test
  void theEmailAboutAnAppForCodes() {
    var email = templates.fill("authenticator-set-up", PRIYA, new AuthenticatorSetUpEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("An app for your " + OurShop.NAME + " codes was set up");
    assertThat(email.text())
        .contains("since 22 December 2026, 12:15 AM, Indian time.")
        .contains("If it was not you", "\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("22 December 2026, 12:15 AM")
        .contains("href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailAboutAChangedPassword() {
    var email = templates.fill("password-changed", PRIYA, new PasswordChangedEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("Your " + OurShop.NAME + " password was changed");
    assertThat(email.text())
        .contains("was changed on 22 December 2026, 12:15 AM, Indian time.")
        .contains("If it was not you", "\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailAboutACopyOfTheData() {
    var email = templates.fill("data-exported", PRIYA, new DataExportedEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("You downloaded a copy of your " + OurShop.NAME + " data");
    assertThat(email.text())
        .isEqualTo(
            """
            On 22 December 2026, 12:15 AM, Indian time, somebody who was signed in to your account downloaded a\
             copy of the data that {shop} keeps about you.

            If it was you, there is nothing to do.

            If it was not you, choose a new password now. That signs out everybody who uses your account:

            https://shop.test/forgot-password

            --\s
            {shop}
            We never ask for your password or a code, not by email and not by phone.
            """.replace("{shop}", OurShop.NAME));
    assertThat(email.html())
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  /** E1 of #167: the last one of an account, which says what is gone, what stays and why. */
  @Test
  void theLastEmailOfAnAccount() {
    var email = templates.fill("account-deleted", PRIYA, new AccountDeletedEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("Your " + OurShop.NAME + " account is deleted");
    assertThat(email.text())
        .isEqualTo(
            """
            On 22 December 2026, 12:15 AM, Indian time, your account at {shop} was deleted on our website.

            Your name, email address, password, saved addresses, cart, wishlist and reviews are gone, and so is any UPI\
             ID or bank account that you gave us to pay back cash. Nobody can sign in any more. This is the last email\
             about the account.

            We keep your orders with their invoices for 8 years, with the name and the address on them, because the\
             law asks for that. They no longer lead to an account.

            If it was not you, somebody knew your password or used a device where you were signed in. We cannot bring\
             the account back. Change the password wherever else you use the same one.

            You are welcome back at any time. A new account begins empty:

            https://shop.test/register

            --\s
            {shop}
            We never ask for your password or a code, not by email and not by phone.
            """.replace("{shop}", OurShop.NAME));
    assertThat(email.html()).contains("<span>22 December 2026, 12:15 AM</span>").contains("<a href=\"https://shop.test/register\"");
  }

  @Test
  void theEmailOfAnOrderPaidInCash() {
    var email = templates.fill("order-placed", PRIYA, new OrderPlacedEmail(cashOrder()));

    assertThat(email.to()).isEqualTo(PRIYA);
    assertThat(email.subject()).isEqualTo("Your order PK2612-00042 is placed");
    assertThat(email.text())
        .isEqualTo(
            """
            Thank you, your order is placed.

            Your order number is PK2612-00042. You pay ₹60,047 in cash when the parcel comes. We deliver it in 2 to\
             4 days. Until we pack it, you can cancel it on its page.

            What you ordered:
            - Samsung Galaxy A56, Black, 128 GB: 2 at ₹29,999 each, ₹59,998

            2 items: ₹59,998
            Delivery: Free
            Cash on Delivery fee: ₹49
            Total: ₹60,047
            Inclusive of GST: CGST ₹4,579.86 and SGST ₹4,579.85.

            We deliver it to:
            Priya Sharma
            Flat 4B
            Lucknow 226001
            Uttar Pradesh
            Phone 98765 43210

            See your order:

            https://shop.test/account/orders/PK2612-00042

            --\s
            {shop}
            We never ask for your password or a code, not by email and not by phone.
            """.replace("{shop}", OurShop.NAME));
    assertThat(email.html())
        .contains("<h1 style=", ">Thank you, your order is placed</h1>")
        .contains("<strong>PK2612-00042</strong>", "<strong>₹60,047</strong> in cash")
        .contains("Until we pack it, you can cancel it on its page.")
        .contains(">Galaxy A56, Black, 128 GB</span>", ">2 at ₹29,999 each</span>", ">₹59,998</td>")
        .contains(">Cash on Delivery fee</td>", ">₹49</td>", ">Free</td>")
        .contains(">Inclusive of GST: CGST ₹4,579.86 and SGST ₹4,579.85.</p>")
        .contains(">Lucknow 226001</span>", ">Uttar Pradesh</span>", ">Phone 98765 43210</span>")
        .contains("<a href=\"https://shop.test/account/orders/PK2612-00042\"")
        .doesNotContain("Discount");
  }

  @Test
  void theEmailOfAPaymentToAnotherStateWithADiscountAndADeliveryFee() {
    var email = templates.fill("payment-confirmed", PRIYA, new PaymentConfirmedEmail(toKerala(), false));

    assertThat(email.subject()).isEqualTo("We have your payment for order PK2612-00043");
    assertThat(email.text())
        .startsWith(
            "We have your payment of ₹30,048.50 for order PK2612-00043. We deliver it in 5 days."
                + " Until we pack it, you can cancel it on its page.\n\nWhat you ordered:\n")
        .contains(
            "\n- Samsung Galaxy A56, Black, 128 GB: 1 at ₹29,999 each, ₹29,999\n"
                + "- Spigen Clear Case: 1 at ₹999.50 each, ₹999.50\n\n2 items: ₹30,998.50\n")
        .contains(
            "\nDiscount: -₹1,000\nDelivery: ₹50\nTotal: ₹30,048.50\nInclusive of GST: IGST ₹4,583.67.\n")
        .contains("\nFlat 4B\nLotus Apartments\nNear the temple\nKochi 682001\nKerala\n")
        .doesNotContain("cash", "Cash", "CGST");
    assertThat(email.html())
        .contains(">We have your payment</h1>", ">Spigen</span>", ">Clear Case</span>")
        .contains(">Discount</td>", ">-₹1,000</td>", ">₹50</td>", "IGST ₹4,583.67.")
        .contains(">Lotus Apartments</span>", ">Near the temple</span>")
        .contains("Until we pack it, you can cancel it on its page.")
        .doesNotContain("Cash on Delivery", "time to pay");
  }

  /** E2 of #144: an order that a late payment brought back from the shop's cancel says so, in one sentence more. */
  @Test
  void theEmailOfAPaymentThatBroughtTheOrderBack() {
    var email = templates.fill("payment-confirmed", PRIYA, new PaymentConfirmedEmail(toKerala(), true));

    assertThat(email.subject()).isEqualTo("We have your payment for order PK2612-00043");
    assertThat(email.text())
        .startsWith(
            "We have your payment of ₹30,048.50 for order PK2612-00043. It reached us after the time to pay ran out,"
                + " so we had cancelled the order; it is confirmed again now. We deliver it in 5 days."
                + " Until we pack it, you can cancel it on its page.\n\nWhat you ordered:\n");
    assertThat(email.html())
        .contains(
            "It reached us after the time to pay ran out, so we had cancelled the order; it is confirmed again now.")
        .contains("Until we pack it, you can cancel it on its page.");
  }

  /** E1 of #144: a late payment goes back, with the sentence of its reason, its amount and the order's page. */
  @Test
  void theEmailOfALatePaymentThatGoesBack() {
    var sentences =
        Map.of(
            LatePaymentEmail.Why.OUT_OF_STOCK,
            "Your payment for order PK2612-00048 reached us after its time to pay ran out, and by then its items were"
                + " no longer in stock, so the order is cancelled.",
            LatePaymentEmail.Why.COUPON_GIVEN_BACK,
            "Your payment for order PK2612-00048 reached us after its time to pay ran out, and we had cancelled the"
                + " order, which also gave its coupon back.",
            LatePaymentEmail.Why.CANCELLED_FIRST,
            "Your payment for order PK2612-00048 reached us after the order was cancelled.",
            LatePaymentEmail.Why.PAID_ALREADY,
            "We received two payments for order PK2612-00048. The order is paid, and the second payment goes back to"
                + " you.");
    assertThat(sentences).hasSize(LatePaymentEmail.Why.values().length);
    sentences.forEach(
        (why, sentence) -> {
          var email = templates.fill("late-payment", PRIYA, late(why));

          assertThat(email.subject()).isEqualTo("Your payment for order PK2612-00048 goes back to you");
          assertThat(email.text())
              .startsWith(
                  sentence
                      + "\n\nWe have started the refund of ₹29,999 back to the account or card that you paid with."
                      + " We email you again when it is on its way, and your bank shows it within 7 working days"
                      + " after that.\n\nSee your order:\n\nhttps://shop.test/account/orders/PK2612-00048\n\n");
          sentences.values().stream()
              .filter(other -> !other.equals(sentence))
              .forEach(other -> assertThat(email.text()).doesNotContain(other));
          String html = email.html().replaceAll("\\s+", " ");
          assertThat(html)
              .contains(">Your payment goes back to you</h1>", ">PK2612-00048</strong>", ">₹29,999</strong>")
              .contains(sentence.replace("PK2612-00048", "<strong>PK2612-00048</strong>"))
              .contains("within 7 working days", "<a href=\"https://shop.test/account/orders/PK2612-00048\"");
        });
  }

  /** E2, E4 of #142: why the order is cancelled, that money comes back by itself, and where the order is. */
  @Test
  void theEmailOfAnOrderWhoseTimeToPayRanOut() {
    var email = templates.fill("payment-ran-out", PRIYA, EXAMPLES.get("payment-ran-out"));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00045 is cancelled");
    // E3 of #144: a payment that comes late either brings the order back or goes back whole.
    assertThat(email.text())
        .startsWith(
            "We did not receive the payment for order PK2612-00045 within its time to pay, so we have cancelled it.\n\n"
                + "If money left your account for this order, you need to do nothing: we email you again, either to"
                + " confirm the order, if its items are still in stock, or to say that all of the money goes back to"
                + " you.\n\n"
                + "See your order:\n\nhttps://shop.test/account/orders/PK2612-00045\n\n")
        .doesNotContain("₹", "Galaxy", "Lucknow");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">Your order is cancelled</h1>", ">PK2612-00045</strong>", "all of the money goes back to you")
        .contains("<a href=\"https://shop.test/account/orders/PK2612-00045\"", ">See your order</a>")
        .doesNotContain("₹");
  }

  /** E1 of #149: the parcel left with a courier who has a tracking page, for an order paid online. */
  @Test
  void theEmailOfAParcelWithItsLink() {
    var email = templates.fill("order-shipped", PRIYA, EXAMPLES.get("order-shipped"));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00043 is on its way");
    assertThat(email.text())
        .startsWith(
            "Your order PK2612-00043 has left us with Swift Couriers. Its tracking number is AWB 123.\n\n"
                + "Follow your parcel:\n\nhttps://courier.example/track/AWB%20123\n\n"
                + "Your GST invoice is PK/26-27/000123. You can download it on your order's page.\n\n")
        .contains("Galaxy A56", "Clear Case", "\nhttps://shop.test/account/orders/PK2612-00043\n")
        .doesNotContain("Ask Swift Couriers", "in cash");
    assertThat(email.html())
        .contains(">Your order is on its way</h1>", ">PK2612-00043</strong>", ">Swift Couriers</strong>")
        .contains(">AWB 123</strong>", ">PK/26-27/000123</strong>", "Galaxy A56")
        .contains("<a href=\"https://courier.example/track/AWB%20123\"", ">Follow your parcel</a>")
        .contains("<a href=\"https://shop.test/account/orders/PK2612-00043\"", ">See your order</a>")
        .doesNotContain("Ask <span", "in cash");
  }

  /** E2 of #149: a courier without a tracking page, and an order to be paid in cash at the door. */
  @Test
  void theEmailOfAParcelWithoutALinkPaidInCash() {
    var email =
        templates.fill(
            "order-shipped",
            PRIYA,
            new OrderShippedEmail(cashOrder(), "Town Post", "TP-42", null, "PK/26-27/000124", true));

    assertThat(email.text())
        .startsWith(
            "Your order PK2612-00042 has left us with Town Post. Its tracking number is TP-42. Ask Town Post with"
                + " this number where your parcel is.\n\n"
                + "Please keep ₹60,047 ready for the courier, in cash.\n\n"
                + "Your GST invoice is PK/26-27/000124.")
        .doesNotContain("Follow your parcel", "courier.example");
    assertThat(email.html())
        .contains("Ask <span>Town Post</span> with this number where your parcel is.", ">₹60,047</strong>")
        .doesNotContain("Follow your parcel");
    assertThatThrownBy(() -> new OrderShippedEmail(cashOrder(), "Town Post", "TP-42", "http://x.example/1", "PK/1", true))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /**
   * S4 of #150: the parcel reached its shopper. E1 of #455: on the day that the admin gave, without a time, because the
   * moment of the press is not when the courier delivered it.
   */
  @Test
  void theEmailOfADelivery() {
    var email = templates.fill("order-delivered", PRIYA, EXAMPLES.get("order-delivered"));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00042 was delivered");
    assertThat(email.text())
        .startsWith("Your order PK2612-00042 was delivered on 27 December 2026.\n\n")
        .contains("Galaxy A56", "\nhttps://shop.test/account/orders/PK2612-00042\n")
        .doesNotContain("review", "return", "in cash", " PM", " AM");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">Your order was delivered</h1>", ">PK2612-00042</strong>", ">27 December 2026</strong>.")
        .contains("Galaxy A56", "<a href=\"https://shop.test/account/orders/PK2612-00042\"", ">See your order</a>");
    assertThatThrownBy(() -> new OrderDeliveredEmail(cashOrder(), null)).isInstanceOf(NullPointerException.class);
  }

  /** X4 of #152: the parcel of an order paid online came back, and its whole amount goes back. */
  @Test
  void theEmailOfAnOrderPaidOnlineThatCameBack() {
    var email = templates.fill("order-sent-back", PRIYA, EXAMPLES.get("order-sent-back"));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00043 came back to us");
    assertThat(email.text())
        .startsWith(
            "The courier could not deliver your order PK2612-00043, and brought it back to us.\n\n"
                + "We have started the refund of ₹30,048.50, the whole amount, back to the account or card that you"
                + " paid with. We email you again when it is on its way, and your bank shows it within 7 working days"
                + " after that.\n\n"
                + "If you still want it, please place a new order.\n\n"
                + "What you ordered:")
        .contains("Galaxy A56", "Clear Case", "\nhttps://shop.test/account/orders/PK2612-00043\n")
        .doesNotContain("nothing to pay", "If money left");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">Your order came back to us</h1>", ">PK2612-00043</strong>", ">₹30,048.50</strong>, the whole")
        .contains("If you still want it, please place a new order.", ">See your order</a>")
        .doesNotContain("nothing to pay");
  }

  /** W1 of #151: a return asked for, with the reason in the shopper's words and the way back at the shop's cost. */
  @Test
  void theEmailOfAReturnAskedFor() {
    var email = templates.fill("order-return-requested", PRIYA, EXAMPLES.get("order-return-requested"));

    assertThat(email.subject()).isEqualTo("We have your request to return order PK2612-00042");
    assertThat(email.text())
        .startsWith(
            "You asked us to return your order PK2612-00042, because it arrived damaged.\n\n"
                + "We will get in touch to arrange how it comes back to us. You pay nothing for that.\n\n"
                + "Once it is back with us and checked, we write to you again.\n\n"
                + "What you ordered:")
        .contains("Galaxy A56", "\nhttps://shop.test/account/orders/PK2612-00042\n")
        .doesNotContain("refund", "does not work", "not what you ordered");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">We have your request to return your order</h1>", ">PK2612-00042</strong>, because it arrived damaged.")
        .contains("You pay nothing for that.", ">See your order</a>")
        .doesNotContain("does not work", "not what you ordered");
    Map<OrderReturnRequestedEmail.Why, String> said =
        Map.of(
            OrderReturnRequestedEmail.Why.DAMAGED, "because it arrived damaged.",
            OrderReturnRequestedEmail.Why.FAULTY, "because it does not work as it should.",
            OrderReturnRequestedEmail.Why.WRONG_ITEM, "because it is not what you ordered.");
    assertThat(said).as("every reason").containsOnlyKeys(OrderReturnRequestedEmail.Why.values());
    said.forEach(
        (why, words) -> {
          var each = templates.fill("order-return-requested", PRIYA, new OrderReturnRequestedEmail(cashOrder(), why));
          assertThat(each.text()).as(why.name()).contains("PK2612-00042, " + words + "\n");
          assertThat(each.html().replaceAll("\\s+", " ")).as(why.name()).contains("</strong>, " + words + " </p>");
          said.values().stream()
              .filter(other -> !other.equals(words))
              .forEach(other -> assertThat(each.text()).as(why.name()).doesNotContain(other));
        });
    assertThatThrownBy(() -> new OrderReturnRequestedEmail(cashOrder(), null))
        .isInstanceOf(NullPointerException.class);
  }

  /** W2 of #151: a return declined, with the admin's reason as they wrote it, as text and never as markup. */
  @Test
  void theEmailOfAReturnDeclined() {
    var email = templates.fill("order-return-declined", PRIYA, EXAMPLES.get("order-return-declined"));

    assertThat(email.subject()).isEqualTo("We could not accept the return of order PK2612-00043");
    assertThat(email.text())
        .startsWith(
            "We could not accept the return of your order PK2612-00043.\n\n"
                + "Why: The seal is broken and the screen has a deep scratch.\n\n"
                + "If you have sent it to us already, we send it back to you. If you think we are wrong, please write"
                + " to us.\n\n"
                + "What you ordered:")
        .contains("Galaxy A56", "Clear Case", "\nhttps://shop.test/account/orders/PK2612-00043\n")
        .doesNotContain("refund");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">We could not accept the return of your order</h1>", ">PK2612-00043</strong>.")
        .contains("Why: <span>The seal is broken and the screen has a deep scratch.</span>", ">See your order</a>");
    var marked =
        templates.fill(
            "order-return-declined", PRIYA, new OrderReturnDeclinedEmail(cashOrder(), "<b>Opened</b> & used"));
    assertThat(marked.html()).contains("&lt;b&gt;Opened&lt;/b&gt; &amp; used").doesNotContain("<b>Opened");
    assertThatThrownBy(() -> new OrderReturnDeclinedEmail(cashOrder(), " "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderReturnDeclinedEmail(cashOrder(), null))
        .isInstanceOf(NullPointerException.class);
  }

  /** X4 of #152: the parcel of an order in cash came back, so there is nothing to pay and nothing to refund. */
  @Test
  void theEmailOfAnOrderInCashThatCameBack() {
    var email = templates.fill("order-sent-back", PRIYA, new OrderSentBackEmail(cashOrder(), true, null));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00042 came back to us");
    assertThat(email.text())
        .startsWith(
            "The courier could not deliver your order PK2612-00042, and brought it back to us.\n\n"
                + "It was to be paid in cash on delivery, so there is nothing to pay.\n\n"
                + "If you still want it, please place a new order.\n\n")
        .doesNotContain("refund", "If money left");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains("It was to be paid in cash on delivery, so there is nothing to pay.")
        .doesNotContain("refund");
    assertThat(
            templates
                .fill("order-sent-back", PRIYA, new OrderSentBackEmail(toKerala(), false, null))
                .text())
        .as("paid online, and nothing was kept")
        .contains("If money left your account for this order, it goes back to you, and you need to do nothing.")
        .doesNotContain("refund of", "nothing to pay");
    assertThatThrownBy(() -> new OrderSentBackEmail(cashOrder(), true, new Money(100)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderSentBackEmail(toKerala(), false, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** X3 of #401: a return of an order paid online accepted, and its whole amount on its way back. */
  @Test
  void theEmailOfAReturnAcceptedOfAnOrderPaidOnline() {
    var email = templates.fill("order-returned", PRIYA, EXAMPLES.get("order-returned"));

    assertThat(email.subject()).isEqualTo("We have accepted the return of order PK2612-00043");
    assertThat(email.text())
        .startsWith(
            "Your order PK2612-00043 is back with us, and we have accepted its return.\n\n"
                + "We have started the refund of ₹30,048.50, the whole amount, back to the account or card that you"
                + " paid with. We email you again when it is on its way, and your bank shows it within 7 working days"
                + " after that.\n\n"
                + "What you ordered:")
        .contains("Galaxy A56", "Clear Case", "\nhttps://shop.test/account/orders/PK2612-00043\n")
        .doesNotContain("cash", "UPI", "If money left");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">We have accepted the return of your order</h1>", ">PK2612-00043</strong>")
        .contains(">₹30,048.50</strong>, the whole amount", ">See your order</a>")
        .doesNotContain("UPI");
    assertThat(
            templates
                .fill("order-returned", PRIYA, new OrderReturnedEmail(toKerala(), false, null))
                .text())
        .as("paid online, and nothing was kept")
        .contains("If money left your account for this order, it goes back to you, and you need to do nothing.")
        .doesNotContain("refund of", "UPI");
  }

  /** X3 of #401: a return of an order in cash accepted, and its cash to be paid back to a UPI ID or bank account. */
  @Test
  void theEmailOfAReturnAcceptedOfAnOrderInCash() {
    var email = templates.fill("order-returned", PRIYA, new OrderReturnedEmail(cashOrder(), true, new Money(3_004_850)));

    assertThat(email.subject()).isEqualTo("We have accepted the return of order PK2612-00042");
    assertThat(email.text())
        .startsWith(
            "Your order PK2612-00042 is back with us, and we have accepted its return.\n\n"
                + "You paid ₹30,048.50 in cash on delivery. We pay it back to a UPI ID or bank account of yours within 7"
                + " working days, and we will get in touch to ask which one.\n\n"
                + "What you ordered:")
        .doesNotContain("refund of", "account or card", "If money left");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains("You paid <strong>₹30,048.50</strong> in cash on delivery. We pay it back to a UPI ID or bank")
        .doesNotContain("account or card");
    assertThatThrownBy(() -> new OrderReturnedEmail(cashOrder(), true, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderReturnedEmail(toKerala(), false, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderReturnedEmail(cashOrder(), true, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /**
   * X1 of #403: a return accepted with a replacement of the same item. It says that nothing is refunded, and names no
   * money, no refund and no credit note.
   */
  @Test
  void theEmailOfAReturnAcceptedWithAReplacement() {
    var email = templates.fill("replacement-due", PRIYA, EXAMPLES.get("replacement-due"));

    assertThat(email.subject()).isEqualTo("We are sending a replacement for order PK2612-00042");
    assertThat(email.text())
        .startsWith(
            "Your order PK2612-00042 is back with us, and we have accepted its return.\n\n"
                + "As you chose, we are sending you the same item again, at no charge. You keep what you paid, and"
                + " nothing is refunded.\n\n"
                + "We email you again when it is on its way.\n\n"
                + "What you ordered:")
        .contains("https://shop.test/account/orders/PK2612-00042")
        .doesNotContain("refund of", "credit note", "UPI", "account or card", "cash on delivery. We pay");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(
            ">We are sending you a replacement</h1>",
            "Your order <strong>PK2612-00042</strong> is back with us, and we have accepted its return.",
            "As you chose, we are sending you the same item again, at no charge. You keep what you paid, and nothing"
                + " is refunded.",
            "We email you again when it is on its way.")
        .doesNotContain("refund of", "credit note");
    assertThatThrownBy(() -> new ReplacementDueEmail(null)).isInstanceOf(NullPointerException.class);
  }

  /**
   * E1 of #435: the replacement left, with its tracking link and the number of its challan. It asks for no money, also
   * for an order that was paid in cash.
   */
  @Test
  void theEmailOfAReplacementThatLeft() {
    var email = templates.fill("replacement-shipped", PRIYA, EXAMPLES.get("replacement-shipped"));

    assertThat(email.subject()).isEqualTo("Your replacement for order PK2612-00042 is on its way");
    assertThat(email.text())
        .startsWith(
            "The replacement for your order PK2612-00042 has left us with Swift Couriers. Its tracking number is"
                + " AWB 456.\n\n"
                + "It comes at no charge, so there is nothing to pay.\n\n"
                + "Follow your parcel:\n\n"
                + TRACKING_LINK
                + "\n\n"
                + "It travels with delivery challan DC/26-27/000001, under the GST invoice of your order. You can"
                + " download both on your order's page.\n\n")
        .contains("Galaxy A56", "https://shop.test/account/orders/PK2612-00042")
        .doesNotContain("ready for the courier", "in cash", "refund");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(
            ">Your replacement is on its way</h1>",
            "The replacement for your order <strong>PK2612-00042</strong> has left us with <strong>Swift"
                + " Couriers</strong>.",
            "It comes at no charge, so there is nothing to pay.",
            ">Follow your parcel</a>",
            "delivery challan <strong>DC/26-27/000001</strong>")
        .doesNotContain("in cash");
  }

  /** E1 of #435: a courier without a tracking page says to ask the courier. */
  @Test
  void theEmailOfAReplacementWithoutALink() {
    var email =
        templates.fill(
            "replacement-shipped",
            PRIYA,
            new ReplacementShippedEmail(toKerala(), "Town Post", "TP-43", null, "DC/26-27/000002"));

    assertThat(email.text())
        .contains("Its tracking number is TP-43. Ask Town Post with this number where your parcel is.")
        .doesNotContain("Follow your parcel", "courier.example");
    assertThat(email.html())
        .contains("Ask <span>Town Post</span> with this number where your parcel is.")
        .doesNotContain("Follow your parcel");
    assertThatThrownBy(() -> new ReplacementShippedEmail(toKerala(), "Town Post", "TP-43", "http://x.example/1", "DC/1"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ReplacementShippedEmail(toKerala(), "Town Post", "TP-43", null, null))
        .isInstanceOf(NullPointerException.class);
  }

  /**
   * C3 of #453: the right tracking number of an order on its way, with its link, after an admin corrected a mistyped
   * one. It says that the earlier email was wrong, and never names the wrong number.
   */
  @Test
  void theEmailOfACorrectedTrackingNumber() {
    var email = templates.fill("tracking-number-corrected", PRIYA, EXAMPLES.get("tracking-number-corrected"));

    assertThat(email.subject()).isEqualTo("The right tracking number of your order PK2612-00042");
    assertThat(email.text())
        .startsWith(
            "The tracking number in our earlier email about your order PK2612-00042 was wrong. We are sorry for the"
                + " trouble.\n\n"
                + "The right tracking number is AWB 457, with Swift Couriers.\n\n"
                + "Follow your parcel:\n\n"
                + TRACKING_LINK
                + "\n\n"
                + "Your order's page shows the right number too.\n\n")
        .contains("Galaxy A56", "https://shop.test/account/orders/PK2612-00042")
        .doesNotContain("replacement", "Ask Swift Couriers");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(
            ">The right tracking number of your order</h1>",
            "The tracking number in our earlier email about your order <strong>PK2612-00042</strong> was wrong.",
            "The right tracking number is <strong>AWB 457</strong>, with <strong>Swift Couriers</strong>.",
            ">Follow your parcel</a>")
        .doesNotContain("replacement");
  }

  /** R1 and C14 of #453: the replacement's parcel, with a courier that has no tracking page. */
  @Test
  void theEmailOfACorrectedTrackingNumberOfAReplacementWithoutALink() {
    var email =
        templates.fill(
            "tracking-number-corrected",
            PRIYA,
            new TrackingNumberCorrectedEmail(toKerala(), "Town Post", "TP-44", null, true));

    assertThat(email.subject()).startsWith("The right tracking number of your replacement for order ");
    assertThat(email.text())
        .contains(
            "The tracking number in our earlier email about the replacement for your order ",
            "The right tracking number is TP-44, with Town Post. Ask Town Post with this number where your parcel is.")
        .doesNotContain("Follow your parcel", "courier.example");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(
            ">The right tracking number of your replacement</h1>",
            "about the replacement for your order <strong>",
            "Ask <span>Town Post</span> with this number where your parcel is.")
        .doesNotContain("Follow your parcel");
    assertThatThrownBy(() -> new TrackingNumberCorrectedEmail(toKerala(), "Town Post", "TP-44", "http://x.example/1", true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TrackingNumberCorrectedEmail(toKerala(), "Town Post", null, null, true))
        .isInstanceOf(NullPointerException.class);
  }

  /** E2 of #435: the replacement reached its shopper. E2 of #455: on the day that the admin gave, without a time. */
  @Test
  void theEmailOfADeliveredReplacement() {
    var email = templates.fill("replaced", PRIYA, EXAMPLES.get("replaced"));

    assertThat(email.subject()).isEqualTo("The replacement for order PK2612-00042 was delivered");
    assertThat(email.text())
        .startsWith("The replacement for your order PK2612-00042 was delivered on 29 December 2026.\n\n")
        .contains("Galaxy A56", "\nhttps://shop.test/account/orders/PK2612-00042\n")
        .doesNotContain("refund", "in cash", " PM", " AM");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">Your replacement was delivered</h1>", ">29 December 2026</strong>.", ">See your order</a>");
    assertThatThrownBy(() -> new ReplacedEmail(cashOrder(), null)).isInstanceOf(NullPointerException.class);
  }

  /**
   * X1 of #402: the cash of a returned order paid back by UPI. It names the amount, the way and the bank's reference,
   * and never where the money went.
   */
  @Test
  void theEmailOfCashPaidBackByUpi() {
    var email = templates.fill("cash-paid-back", PRIYA, EXAMPLES.get("cash-paid-back"));

    assertThat(email.subject()).isEqualTo("We have paid back the cash of order PK2612-00048");
    assertThat(email.text())
        .startsWith(
            "We have paid back ₹30,048.50, the cash that you paid on delivery for order PK2612-00048, by UPI.\n\n"
                + "The bank's reference of the payment is 412345678901. Your bank's statement shows the same number."
                + "\n\nSee your order:\n\nhttps://shop.test/account/orders/PK2612-00048\n\n-- \n")
        .doesNotContain("bank transfer", "@");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(">We have paid back your cash</h1>", "We have paid back <strong>₹30,048.50</strong>, the cash")
        .contains("order <strong>PK2612-00048</strong>, by UPI.", "reference of the payment is <strong>412345678901")
        .contains(">See your order</a>")
        .doesNotContain("bank transfer", "EXAMPLE", "60,047", "@");
  }

  /** X2 of #402: the same by bank transfer, and an email of nothing is refused. */
  @Test
  void theEmailOfCashPaidBackByBankTransfer() {
    var email =
        templates.fill(
            "cash-paid-back",
            PRIYA,
            new CashPaidBackEmail(
                "PK2612-00049",
                "/account/orders/PK2612-00049",
                new Money(2_999_900),
                CashPaidBackEmail.Way.BANK_TRANSFER,
                "SBIN526363123456"));

    assertThat(email.text())
        .startsWith(
            "We have paid back ₹29,999, the cash that you paid on delivery for order PK2612-00049, by bank transfer.\n\n"
                + "The bank's reference of the payment is SBIN526363123456.")
        .doesNotContain("UPI");
    assertThat(email.html().replaceAll("\\s+", " "))
        .contains(", by bank transfer.", "<strong>SBIN526363123456</strong>")
        .doesNotContain("by UPI");
    assertThatThrownBy(
            () ->
                new CashPaidBackEmail(
                    "PK2612-00049", "/account/orders/PK2612-00049", Money.ZERO, CashPaidBackEmail.Way.UPI, "412345678901"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** E1 of #137: a shopper cancelled an order paid online, and its refund has started. */
  @Test
  void theEmailOfACancelWhoseRefundStarted() {
    var email = templates.fill("order-cancelled", PRIYA, EXAMPLES.get("order-cancelled"));

    assertThat(email.subject()).isEqualTo("Your order PK2612-00047 is cancelled");
    assertThat(email.text())
        .startsWith(
            "Order PK2612-00047 is cancelled, as you asked.\n\n"
                + "We have started the refund of ₹60,047.50 back to the account or card that you paid with."
                + " We email you again when it is on its way, and your bank shows it within 7 working days after"
                + " that.\n\n"
                + "See your order:\n\nhttps://shop.test/account/orders/PK2612-00047\n\n")
        .doesNotContain("cash", "not paid");
    assertThat(email.html())
        .contains(">Your order is cancelled</h1>", ">PK2612-00047</strong>", ">₹60,047.50</strong>")
        .contains("within 7 working days", "<a href=\"https://shop.test/account/orders/PK2612-00047\"")
        .doesNotContain("cash", "not paid");
  }

  /** E2 and E3 of #137: an order that was not paid yet, and one to be paid in cash, name no amount. */
  @Test
  void theEmailOfACancelOfAnOrderThatWasNotPaid() {
    var notYet = templates.fill("order-cancelled", PRIYA, cancelled(OrderCancelledEmail.Paid.NOT_YET, null));
    var cash = templates.fill("order-cancelled", PRIYA, cancelled(OrderCancelledEmail.Paid.IN_CASH, null));

    assertThat(notYet.text())
        .startsWith(
            "Order PK2612-00047 is cancelled, as you asked.\n\n"
                + "It was not paid yet. If money left your account for this order, it goes back to you, and you need"
                + " to do nothing.\n\nSee your order:\n")
        .doesNotContain("₹", "refund", "cash");
    assertThat(cash.text())
        .startsWith(
            "Order PK2612-00047 is cancelled, as you asked.\n\n"
                + "It was to be paid in cash on delivery, so you pay nothing for it.\n\nSee your order:\n")
        .doesNotContain("₹", "refund", "money left");
    assertThat(notYet.html()).contains("It was not paid yet.").doesNotContain("₹", "refund", "cash on delivery");
    assertThat(cash.html()).contains("you pay nothing for it").doesNotContain("₹", "refund", "money left");
  }

  /** A11 of #153: the shop cancelled the order, and its first line says why, in the words that a shopper is told. */
  @Test
  void theEmailOfACancelByTheShopSaysWhy() {
    var said =
        Map.of(
            OrderCancelledEmail.Why.YOU_ASKED,
            "We have cancelled order PK2612-00047, as you asked us to.",
            OrderCancelledEmail.Why.OUT_OF_STOCK,
            "We are sorry: we have cancelled order PK2612-00047, because we cannot send it. The item is out of stock,"
                + " or the one we have is damaged.",
            OrderCancelledEmail.Why.ADDRESS_NOT_REACHABLE,
            "We are sorry: we have cancelled order PK2612-00047, because we cannot deliver to its address.",
            OrderCancelledEmail.Why.COULD_NOT_CONFIRM,
            "We are sorry: we have cancelled order PK2612-00047, because we could not confirm it.",
            OrderCancelledEmail.Why.OTHER,
            "We are sorry: we have cancelled order PK2612-00047.");
    assertThat(said.keySet()).containsExactlyInAnyOrder(OrderCancelledEmail.Why.values());

    for (var why : OrderCancelledEmail.Why.values()) {
      var email =
          templates.fill(
              "order-cancelled",
              PRIYA,
              new OrderCancelledEmail(
                  "PK2612-00047",
                  "/account/orders/PK2612-00047",
                  OrderCancelledEmail.Paid.ONLINE,
                  new Money(6004750),
                  why));

      assertThat(email.subject()).isEqualTo("Your order PK2612-00047 is cancelled");
      assertThat(email.text())
          .as("%s", why)
          .startsWith(
              said.get(why)
                  + "\n\nWe have started the refund of ₹60,047.50 back to the account or card that you paid with.")
          .doesNotContain("as you asked.", "fraud");
      String html = email.html().replaceAll("\\s+", " ");
      assertThat(html)
          .as("%s", why)
          .contains(said.get(why).replace("PK2612-00047", "<strong>PK2612-00047</strong>"))
          .contains(">₹60,047.50</strong>")
          .doesNotContain("is cancelled, as you asked", "fraud");
    }
  }

  /** R1 of #145: how much came back, of which order, when it shows, and where the order is. */
  @Test
  void theEmailOfARefund() {
    var email = templates.fill("refund-processed", PRIYA, EXAMPLES.get("refund-processed"));

    assertThat(email.subject()).isEqualTo("Your refund for order PK2612-00046 is on its way");
    assertThat(email.text())
        .startsWith(
            "We have sent ₹60,047.50 of order PK2612-00046 back to the account or card that you paid with.\n\n"
                + "Your bank shows it within 7 working days, and you need to do nothing.\n\n"
                + "See your order:\n\nhttps://shop.test/account/orders/PK2612-00046\n\n");
    assertThat(email.html())
        .contains(">Your refund is on its way</h1>", ">₹60,047.50</strong>", ">PK2612-00046</strong>")
        .contains("<a href=\"https://shop.test/account/orders/PK2612-00046\"", ">See your order</a>");
  }

  private static OrderCancelledEmail cancelled(OrderCancelledEmail.Paid paid, Money refund) {
    return new OrderCancelledEmail("PK2612-00047", "/account/orders/PK2612-00047", paid, refund);
  }

  private static LatePaymentEmail late(LatePaymentEmail.Why why) {
    return new LatePaymentEmail("PK2612-00048", "/account/orders/PK2612-00048", new Money(2999900), why);
  }

  /** What a shopper or an admin typed, as the order keeps it. */
  @Test
  void whatAnOrderHoldsIsNeverMoreThanText() {
    var harm = "<script>alert(1)</script> \"Priya\"\r\nBcc: everybody@example.com ${7 * 7} [[${7 * 7}]]";
    var order =
        new EmailedOrder(
            "PK2612-00044",
            "/account/orders/PK2612-00044",
            List.of(new EmailedOrder.Line(harm, harm, harm, 1, new Money(100), new Money(100))),
            1,
            new Money(100),
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            new Money(100),
            false,
            Money.ZERO,
            Money.ZERO,
            new Money(15),
            new EmailedOrder.Address(harm, "9876543210", harm, harm, harm, harm, "682001", "Kerala"),
            1,
            1);

    var email = templates.fill("order-placed", PRIYA, new OrderPlacedEmail(order));

    assertThat(email.html())
        .contains("&lt;script&gt;alert(1)&lt;/script&gt; &quot;Priya&quot;")
        .doesNotContain("<script", "49");
    assertThat(email.subject()).isEqualTo("Your order PK2612-00044 is placed");
    assertThat(email.text()).doesNotContain("49");
  }

  /** Two phones in cash inside the shop's own state, with a fee for cash. */
  static EmailedOrder cashOrder() {
    return new EmailedOrder(
        "PK2612-00042",
        "/account/orders/PK2612-00042",
        List.of(
            new EmailedOrder.Line(
                "Samsung", "Galaxy A56", "Black, 128 GB", 2, new Money(2_999_900), new Money(5_999_800))),
        2,
        new Money(5_999_800),
        Money.ZERO,
        Money.ZERO,
        new Money(4_900),
        new Money(6_004_700),
        true,
        new Money(457_986),
        new Money(457_985),
        Money.ZERO,
        new EmailedOrder.Address(
            "Priya Sharma", "9876543210", "Flat 4B", null, null, "Lucknow", "226001", "Uttar Pradesh"),
        2,
        4);
  }

  /** A phone and a cover to Kerala, paid online, with a discount and a fee of delivery. */
  static EmailedOrder toKerala() {
    return new EmailedOrder(
        "PK2612-00043",
        "/account/orders/PK2612-00043",
        List.of(
            new EmailedOrder.Line(
                "Samsung", "Galaxy A56", "Black, 128 GB", 1, new Money(2_999_900), new Money(2_999_900)),
            new EmailedOrder.Line("Spigen", "Clear Case", "", 1, new Money(99_950), new Money(99_950))),
        2,
        new Money(3_099_850),
        new Money(100_000),
        new Money(5_000),
        Money.ZERO,
        new Money(3_004_850),
        false,
        Money.ZERO,
        Money.ZERO,
        new Money(458_367),
        new EmailedOrder.Address(
            "Priya Sharma",
            "9876543210",
            "Flat 4B",
            "Lotus Apartments",
            "Near the temple",
            "Kochi",
            "682001",
            "Kerala"),
        5,
        5);
  }

  /** The files of this test are under src/test, and their values come from a shopper who means harm. */
  record Order(String name, List<String> products) {}

  @Test
  void aValueIsNeverMoreThanText() {
    var email =
        templates.fill(
            "sample",
            PRIYA,
            new Order(
                "<script>alert(1)</script> \"Priya\"\r\nBcc: everybody@example.com",
                List.of("<img src=x onerror=alert(1)>", "${7 * 7} [[${7 * 7}]] T(java.lang.Runtime)")));

    assertThat(email.html())
        .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
        .contains("title=\"&lt;script&gt;alert(1)&lt;/script&gt; &quot;Priya&quot;")
        .contains("<li>&lt;img src=x onerror=alert(1)&gt;</li>")
        .contains("<li>${7 * 7} [[${7 * 7}]] T(java.lang.Runtime)</li>")
        .doesNotContain("<script", "<img", "49");
    assertThat(email.subject())
        .as("what follows the line break is not a new line in the head of the email")
        .isEqualTo("Your order, <script>alert(1)</script> \"Priya\"");
    assertThat(email.text()).contains("- <img src=x onerror=alert(1)>\n").doesNotContain("49");
  }

  @Test
  void aTemplateWithoutASubjectIsRefused() {
    assertThatThrownBy(() -> templates.fill("no-subject", PRIYA, new Order("Priya", List.of())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("no-subject.txt does not start with a subject");
  }

  /** What the owner's choice will do (#353): another name in the setting, and nothing else. */
  @ParameterizedTest
  @MethodSource("names")
  void anotherNameOfTheShopStandsInEveryEmail(String name) {
    var site = new SiteSettings("https://shop.test");
    var email = new EmailTemplates(site, "Voltbay & ", "Co").fill(name, PRIYA, EXAMPLES.get(name));

    assertThat(email.html())
        .contains(">Voltbay &amp; <span style=\"color: #20c5b5;\">Co</span></div>")
        .contains("Voltbay &amp; Co never asks for your password");
    assertThat(email.text()).contains("\nVoltbay & Co\nWe never ask");
    assertThat(email.subject() + email.html() + email.text()).doesNotContainIgnoringCase("pollux");
    assertThat(new EmailTemplates(site, "Voltbay", "").fill(name, PRIYA, EXAMPLES.get(name)).html())
        .as("a name of one colour")
        .contains("font-weight: 700;\">Voltbay</div>");
  }

  /**
   * It also writes each one into target/emails, where a person can open it in a browser, with the logo
   * written into the page, because a browser does not know the picture that the email carries.
   */
  @ParameterizedTest
  @MethodSource("names")
  void everyEmailLooksLikeOurs(String name) throws IOException {
    assertThat(EXAMPLES).as("an example of every email").containsKey(name);

    var email = templates.fill(name, PRIYA, EXAMPLES.get(name));
    Files.writeString(
        Files.createDirectories(PREVIEWS).resolve(name + ".html"),
        email
            .html()
            .replace(
                "cid:" + EmailLogo.CONTENT_ID,
                "data:image/png;base64,"
                    + Base64.getEncoder().encodeToString(EmailLogo.picture())));

    assertThat(email.html())
        .startsWith("<!doctype html>\n<html lang=\"en\">")
        .contains("<title>" + escaped(email.subject()) + "</title>")
        .contains("<h1 ", escaped(OurShop.NAME) + " never asks for your password")
        .doesNotContain(" th:", "<th:", "<!--");
    assertThat(email.html())
        .as("whatever an email loads tells somebody that it was opened")
        .doesNotContain("url(", "<link", "<style", "background=");
    assertThat(found("src=([^\\s>]+)", email.html()))
        .as("only the logo, which travels inside the email")
        .containsExactly("\"cid:" + EmailLogo.CONTENT_ID + "\"");
    assertThat(email.html())
        .contains(
            "<img src=\"cid:logo\" width=\"36\" height=\"36\" alt=\"\" style=\"display: block; border: 0;\">");
    List<String> links = found("href=\"([^\"]*)\"", email.html());
    assertThat(links)
        .as("every link leads to the shop, but for the courier's page of a parcel")
        .isNotEmpty()
        .filteredOn(link -> !link.equals(TRACKING_LINK))
        .allSatisfy(link -> assertThat(link).startsWith("https://shop.test/"));
    assertThat(links.stream().filter(TRACKING_LINK::equals).count())
        .isEqualTo(
            Set.of("order-shipped", "replacement-shipped", "tracking-number-corrected").contains(name) ? 1 : 0);
    assertThat(found("(?:color:|solid) ([^;]+);", email.html())).isSubsetOf(coloursOfTheTheme());
    assertThat(email.html())
        .as("white on our teal is too faint to read, and the browser tests let it pass for the website")
        .doesNotContain("; color: #ffffff");
    String footer = Files.readString(FILES.resolve("parts/footer.txt"));
    assertThat(email.text()).endsWith("\n\n" + footer.replace("[(${shop})]", OurShop.NAME));
  }

  @ParameterizedTest
  @MethodSource("files")
  void noFileHasAWayToPutInAValueAsCode(Path file) throws IOException {
    String template = Files.readString(file);

    if (file.toString().endsWith(".html")) {
      // Each of these puts a value into the page as it is, so a shopper's name could be a script.
      assertThat(template).doesNotContain("th:utext", "[(", "th:on");
    }
    assertThat(template).as("a long dash").doesNotContain("\u2014");
  }

  static List<Path> files() throws IOException {
    try (var files = Files.walk(FILES)) {
      return files.filter(Files::isRegularFile).sorted().toList();
    }
  }

  static List<String> names() throws IOException {
    return files().stream()
        .filter(file -> file.getParent().equals(FILES))
        .map(file -> file.getFileName().toString().replaceFirst("\\.[a-z]+$", ""))
        .distinct()
        .toList();
  }

  /** As HTML writes it. A name can hold an "&". */
  private static String escaped(String text) {
    return text.replace("&", "&amp;");
  }

  private static List<String> found(String pattern, String html) {
    return Pattern.compile(pattern).matcher(html).results().map(match -> match.group(1)).toList();
  }

  /** The website writes them as hue, saturation and lightness. Many email apps know only the other form. */
  private static List<String> coloursOfTheTheme() throws IOException {
    return Pattern.compile("--[a-z0-9-]+: ([0-9]+) ([0-9]+)% ([0-9]+)%;")
        .matcher(Files.readString(Path.of("../../web/src/styles/globals.css")))
        .results()
        .map(
            colour ->
                hex(
                    Integer.parseInt(colour.group(1)),
                    Integer.parseInt(colour.group(2)) / 100.0,
                    Integer.parseInt(colour.group(3)) / 100.0))
        .toList();
  }

  private static String hex(int hue, double saturation, double lightness) {
    double strength = saturation * Math.min(lightness, 1 - lightness);
    var hex = new StringBuilder("#");
    for (int offset : new int[] {0, 8, 4}) {
      double step = (offset + hue / 30.0) % 12;
      double part = Math.clamp(Math.min(step - 3, 9 - step), -1, 1);
      hex.append("%02x".formatted(Math.round(255 * (lightness - strength * part))));
    }
    return hex.toString();
  }
}
