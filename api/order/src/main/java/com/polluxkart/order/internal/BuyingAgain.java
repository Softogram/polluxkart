package com.polluxkart.order.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.cart.api.PutLine;
import com.polluxkart.cart.api.WantedLine;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * "Buy again" (#356): the lines of a shopper's own past order go into their cart, as far as the cart's rules and the
 * stock allow, at today's prices. The order service reads its own lines and asks the cart, which alone writes a cart.
 * No transaction is open here, so the cart may ask catalog and inventory.
 */
@Service
public class BuyingAgain {

  private static final Logger LOG = LoggerFactory.getLogger(BuyingAgain.class);

  private final OrderBook book;
  private final CartApi cart;

  BuyingAgain(OrderBook book, CartApi cart) {
    this.book = book;
    this.cart = cart;
  }

  /**
   * Puts the lines of this order of the shopper into their cart, each in its old quantity, with the price of one that
   * the order sold it at as the price that the cart remembers as seen. Done twice, the second changes nothing.
   *
   * @throws ServiceException {@code order_not_found} when no order has this number, and when it is another shopper's,
   *     alike, so that nobody learns that it exists; no cart is asked then
   */
  public BoughtAgain buyAgain(UserId shopper, String number) {
    List<BoughtAgain.Sold> sold = book.toBuyAgain(shopper, number);
    if (sold.isEmpty()) {
      // Every order has a line, so no line means no order of this shopper.
      throw new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no such order of this shopper");
    }
    List<PutLine> put =
        cart.putIn(
            shopper,
            sold.stream().map(line -> new WantedLine(line.sku(), line.quantity(), line.unitPrice())).toList());
    var lines = new ArrayList<BoughtAgain.Line>(sold.size());
    for (int i = 0; i < sold.size(); i++) {
      BoughtAgain.Sold line = sold.get(i);
      PutLine outcome = put.get(i);
      lines.add(
          new BoughtAgain.Line(
              line.name(), line.brand(), line.choices(), line.quantity(), outcome.outcome(), outcome.fewerInStock()));
    }
    BoughtAgain bought = new BoughtAgain(lines);
    LOG.atInfo()
        .addKeyValue("event", "order_bought_again")
        .addKeyValue("lines", bought.lines().size())
        .addKeyValue("inCart", bought.inCart())
        .log("a shopper put the lines of a past order into their cart");
    return bought;
  }
}
