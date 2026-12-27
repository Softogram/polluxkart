package com.polluxkart.order.internal;

import com.polluxkart.order.api.LeavingShoppersApi;
import com.polluxkart.order.api.UnfinishedOrder;
import com.polluxkart.order.internal.persistence.LeavingShopperBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lets a shopper go who deletes their account (#167), once nothing of theirs is under way
 * (docs/design/low-level/issue-167-account-deletion.md).
 */
@Service
class LeavingShoppers implements LeavingShoppersApi {

  /** Much longer than an order takes to be placed, and than the step that comes next. */
  static final Duration PROMISE = Duration.ofMinutes(10);

  private final LeavingShopperBook book;
  private final TransactionTemplate transaction;

  LeavingShoppers(LeavingShopperBook book, PlatformTransactionManager transactions) {
    this.book = book;
    this.transaction = new TransactionTemplate(transactions);
  }

  @Override
  public List<UnfinishedOrder> unfinishedOf(UserId shopper) {
    return book.ordersOf(shopper).stream().flatMap(LeavingShoppers::inTheWay).toList();
  }

  @Override
  public void letGo(UserId shopper) {
    transaction.executeWithoutResult(
        status -> {
          // Before the question, so that it also sees an order that was being saved.
          book.close(shopper, PROMISE);
          List<UnfinishedOrder> unfinished = unfinishedOf(shopper);
          if (!unfinished.isEmpty()) {
            // This also takes the promise back: they stay, and may go on buying.
            throw new ServiceException(
                OrderErrorCode.ORDERS_NOT_FINISHED,
                "shopper " + shopper.value() + " has " + unfinished.size() + " orders that are not finished");
          }
        });
  }

  private static Stream<UnfinishedOrder> inTheWay(LeavingShopperBook.Standing order) {
    return Unfinished.reasonOf(order.status(), order.payment(), order.refundRuns())
        .map(reason -> new UnfinishedOrder(order.number(), reason))
        .stream();
  }
}
