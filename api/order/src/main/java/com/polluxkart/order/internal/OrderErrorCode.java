package com.polluxkart.order.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/**
 * What a shopper or an admin meets when checkout, or a move of an order, cannot do what they asked. Nothing changed
 * then.
 */
public enum OrderErrorCode implements ErrorCode {
  /**
   * The address is not in the shopper's book: it was deleted, or it is somebody else's. Both answer alike, so that
   * nobody learns whether an address of another shopper exists.
   */
  DELIVERY_ADDRESS_NOT_FOUND(ErrorCategory.NOT_FOUND, "This address is not in your address book"),
  /** The fresh quote lists a problem, such as a line out of stock: the page asks for it and shows what to change. */
  ORDER_NOT_READY(ErrorCategory.FAILED_PRECONDITION, "Something stops this order"),
  /**
   * The shopper chose to pay in cash, and a rule of cash on delivery does not hold for this order: the area does not
   * offer it, the total is above the highest, or the shopper has the most of open cash orders. The page asks for a
   * fresh quote, which says which.
   */
  COD_NOT_AVAILABLE(ErrorCategory.FAILED_PRECONDITION, "Cash on delivery is not possible for this order"),
  /** The fresh quote's total is not the one that the shopper saw: the page shows the new one and asks again. */
  PRICE_CHANGED(ErrorCategory.FAILED_PRECONDITION, "The total changed since you looked"),
  /**
   * The coupon cannot be used any more, since the quote: its last use went to another order, it was paused, or admins
   * changed what it takes off. The page asks for a fresh quote, which says why. Nothing is held.
   */
  COUPON_REFUSED(ErrorCategory.FAILED_PRECONDITION, "This coupon cannot be used on this order"),
  /** Other shoppers took the last units between the quote and the press. Nothing is held. */
  NOT_ENOUGH_STOCK(ErrorCategory.FAILED_PRECONDITION, "Too few are left of something in your order"),
  /** The idempotency key came before with another address, way to pay or total. A mistake of the page. */
  ORDER_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This attempt came before with other choices"),
  /** Another request of the same attempt is still at work. The same request a moment later gets its order. */
  ORDER_BEING_PLACED(ErrorCategory.CONFLICT, "This order is still being placed"),
  /**
   * The shopper is deleting the account in another window (#167), so no order begins for it. Nothing is held. When the
   * deletion did not happen after all, an order is possible again ten minutes later.
   */
  ACCOUNT_BEING_DELETED(ErrorCategory.FAILED_PRECONDITION, "This account is being deleted"),
  /** Orders that are not finished stand in the way of deleting the account (#167). The page asks which. */
  ORDERS_NOT_FINISHED(ErrorCategory.FAILED_PRECONDITION, "Some orders are not finished yet"),
  /** The transition table has no such move for this mover, such as a shopper who cancels a packed order. */
  ILLEGAL_TRANSITION(ErrorCategory.FAILED_PRECONDITION, "This order cannot make that move"),
  /** Somebody else moved the order first, since the mover looked at it. Look at it again. */
  ORDER_STATUS_CHANGED(ErrorCategory.CONFLICT, "This order changed since you looked"),
  /** No order has this id, or it is another shopper's. Both answer alike, so nobody learns that it exists. */
  ORDER_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such order"),
  /** The idempotency key came before with another move of the order. A mistake of the page. */
  MOVE_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This key came before with another move"),
  /** An admin who cancels an order or declines a return says why, because the shopper is told the reason. */
  MOVE_NOTE_NEEDED(ErrorCategory.INVALID_ARGUMENT, "Say in the note why"),
  /** An admin who cancels an order picks why from the list, because the shopper is told it (#153). */
  CANCEL_REASON_NEEDED(ErrorCategory.INVALID_ARGUMENT, "Choose why the order is cancelled"),
  /**
   * An admin began shipping this packed order with a courier and a tracking number (#149), so it can only be shipped
   * now, with that parcel: not cancelled, and not shipped with another.
   */
  ORDER_BEING_SHIPPED(ErrorCategory.CONFLICT, "Shipping of this order began"),
  /**
   * The parcel is worth the limit of e-way bills or more, tax included, so it leaves only with the number of its e-way
   * bill (#431, Rule 138 of the CGST Rules). Nothing changed. The admin makes it on the portal and types its number.
   */
  EWAY_BILL_NEEDED(ErrorCategory.INVALID_ARGUMENT, "This parcel needs an e-way bill"),
  /** An e-way bill number has twelve digits, spaces aside (#431). Nothing changed. */
  EWAY_BILL_NUMBER_INVALID(ErrorCategory.INVALID_ARGUMENT, "An e-way bill number has twelve digits"),
  /**
   * Another parcel, of this order or another, already names this e-way bill number (#431): one e-way bill is one
   * parcel's. Nothing changed.
   */
  EWAY_BILL_NUMBER_USED(ErrorCategory.CONFLICT, "Another parcel has this e-way bill number"),
  /** The order is paid online, so there is no cash of it for the courier to pay the shop (#150). */
  NOT_PAID_IN_CASH(ErrorCategory.FAILED_PRECONDITION, "This order is not paid in cash"),
  /**
   * The order has not reached its shopper: it is not delivered yet, or the courier brought it back. Its cash is
   * recorded once the order is delivered (#150).
   */
  ORDER_NOT_DELIVERED(ErrorCategory.FAILED_PRECONDITION, "This order is not delivered"),
  /** Somebody recorded the cash of this order already, with another press (#150). Look at the order again. */
  CASH_COLLECTED_ALREADY(ErrorCategory.CONFLICT, "The cash of this order is recorded already"),
  /** The idempotency key recorded the cash of another order before. A mistake of the page. */
  CASH_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This key came before for another order"),
  /**
   * The units back of a parcel that came back (#152) do not fit the order: not one number for each of its lines, or a
   * number below 0 or above its line's quantity. A mistake of the page.
   */
  UNITS_BACK_INVALID(ErrorCategory.INVALID_ARGUMENT, "Give the units back of each line, up to its quantity"),
  /** An admin who writes off a unit of a parcel that came back says why, in the note for the shop (#152). */
  WRITE_OFF_NOTE_NEEDED(ErrorCategory.INVALID_ARGUMENT, "Say in the note why a unit is written off"),
  /**
   * The day of delivery that an admin gave is before the day on which the parcel left the shop (#455), in India: a
   * courier delivers nothing before it has it. Nothing changed.
   */
  DELIVERED_BEFORE_SHIPPING(ErrorCategory.INVALID_ARGUMENT, "The parcel left the shop after this day"),
  /** The day of delivery that an admin gave has not come yet in India (#455). Nothing changed. */
  DELIVERED_IN_THE_FUTURE(ErrorCategory.INVALID_ARGUMENT, "This day has not come yet"),
  /**
   * The days in which a return of this order may be asked for are over (#151): 7 days of India after its day of
   * delivery, as the returns policy says.
   */
  RETURN_WINDOW_OVER(ErrorCategory.FAILED_PRECONDITION, "The time to ask for a return of this order has ended"),
  /**
   * A return of an order paid in cash is accepted only once an admin recorded that the courier paid its cash to the
   * shop (#401), because the shop owes back only cash that it holds. Record the cash first.
   */
  CASH_NOT_RECORDED(ErrorCategory.FAILED_PRECONDITION, "Record the cash of this order first"),
  /**
   * The shop has too few units of a line of this order to send its replacement now (#403). Nothing changed, and nothing
   * is held. The shopper may have a refund instead.
   */
  REPLACEMENT_OUT_OF_STOCK(ErrorCategory.FAILED_PRECONDITION, "Too few are in stock to send a replacement"),
  /**
   * Another admin's press holds the units of this order's replacement at this moment (#403). Look at the order again:
   * it is replaced, or it waits for its return still.
   */
  REPLACEMENT_IN_PROGRESS(ErrorCategory.CONFLICT, "A replacement of this order is being accepted"),
  /**
   * The shop owes no cash of this order (#402): it is not a returned order whose cash is owed, such as one that is
   * delivered or waits for its return. Look at the order again.
   */
  CASH_NOT_OWED(ErrorCategory.FAILED_PRECONDITION, "The shop owes no cash of this order"),
  /** Somebody recorded the cash paid back of this order already, with another press (#402). Look at the order again. */
  CASH_PAID_BACK_ALREADY(ErrorCategory.CONFLICT, "The cash paid back of this order is recorded already"),
  /**
   * The amount is not the whole total that the shopper paid in cash (#402), which the shop pays back in full. Look at
   * the bank's receipt again.
   */
  PAYBACK_AMOUNT_WRONG(ErrorCategory.INVALID_ARGUMENT, "The cash paid back is the whole total of the order"),
  /**
   * The idempotency key recorded the payback of another order, or of this one with other details (#402). A mistake of
   * the page.
   */
  PAYBACK_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This key came before with other details"),
  /**
   * The page showed the order in a status in which no parcel is on its way (#453): one delivered or come back keeps its
   * number. Look at the order again.
   */
  TRACKING_NOT_CORRECTABLE(
      ErrorCategory.FAILED_PRECONDITION, "Only the tracking number of a parcel on its way can be corrected"),
  /** The right number is the number that the page showed (#453). Nothing changed. */
  TRACKING_NUMBER_UNCHANGED(ErrorCategory.INVALID_ARGUMENT, "This is the tracking number now"),
  /**
   * Another admin corrected the tracking number meanwhile to another number (#453). Nothing changed. Look at the order
   * again.
   */
  TRACKING_NUMBER_CHANGED(ErrorCategory.CONFLICT, "Somebody corrected this tracking number since you looked"),
  /**
   * The idempotency key made a correction of another order, or of this one with other numbers (#453). A mistake of the
   * page.
   */
  CORRECTION_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This key came before with other details"),
  /**
   * The open cash orders of one shopper could together reach Rs 2 lakh, which the income tax law forbids taking in
   * cash. Lower the highest total or the most of open orders.
   */
  CASH_LIMITS_TOO_HIGH(ErrorCategory.INVALID_ARGUMENT, "These limits allow Rs 2 lakh or more in cash"),
  /**
   * The order does not wait for a payment online: it is paid in cash, it is paid already, or it was cancelled. Nothing
   * was started.
   */
  ORDER_NOT_AWAITING_PAYMENT(ErrorCategory.FAILED_PRECONDITION, "This order does not wait for a payment"),
  /**
   * The time to pay the order is nearly over, or over: its stock is given back soon after. Nothing was started, so
   * nobody pays for stock that the order may lose.
   */
  PAYMENT_TOO_LATE(ErrorCategory.FAILED_PRECONDITION, "The time to pay this order is over"),
  /** The order has as many attempts to pay as the shop allows. Nothing was started. */
  PAYMENT_ATTEMPTS_USED_UP(ErrorCategory.FAILED_PRECONDITION, "This order cannot be paid again"),
  /** Another request with the same key is still asking Razorpay. The same request a moment later gets its answer. */
  PAYMENT_BEING_CREATED(ErrorCategory.CONFLICT, "This payment is still being started"),
  /**
   * Razorpay did not answer in time, could not be reached, was busy or refused. The attempt is closed, the order and
   * its stock stay as they were, and nothing was charged. A new key starts the next attempt.
   */
  PAYMENT_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "Payments cannot be started just now"),
  /**
   * What the page sent about a payment is not signed by Razorpay for this order. Nothing changed. It does not prove
   * that no money left the shopper's account.
   */
  PAYMENT_NOT_VERIFIED(ErrorCategory.INVALID_ARGUMENT, "This payment could not be confirmed"),
  /**
   * Money for this order is with Razorpay, and somebody or something still has to look at it: it is not taken yet, it is
   * another amount, or the order cannot be confirmed any more. The shopper must not pay again.
   */
  PAYMENT_BEING_CHECKED(ErrorCategory.FAILED_PRECONDITION, "A payment of this order is being checked"),
  /** Razorpay did not say what became of the payment. The same request a moment later may get its answer. */
  PAYMENT_CHECK_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "Payments cannot be checked just now");

  private final ErrorCategory category;
  private final String title;

  OrderErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
