package com.polluxkart.review.internal;

import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.catalog.api.ProductPageOutdated;
import com.polluxkart.review.api.LeavingReviewersApi;
import com.polluxkart.review.internal.persistence.PurchaseBook;
import com.polluxkart.review.internal.persistence.ReviewBook;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Forgets a deleted account (#167). Its purchases go, and the database's foreign key takes their reviews along. A
 * review that is being written at this moment holds its purchase, so the deletion waits for it and deletes it too; one
 * that comes later finds no purchase, and is refused.
 */
@Service
class LeavingReviewers implements LeavingReviewersApi {

  private final PurchaseBook purchases;
  private final ReviewBook reviews;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;

  LeavingReviewers(
      PurchaseBook purchases,
      ReviewBook reviews,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions) {
    this.purchases = purchases;
    this.reviews = reviews;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
  }

  @Override
  public void forget(UserId account) {
    transaction.executeWithoutResult(
        status -> {
          List<UUID> shown = reviews.publishedProductsOf(account.value());
          purchases.deleteOf(account.value());
          shown.forEach(product -> events.publishEvent(new ProductPageOutdated(new ProductId(product))));
        });
  }
}
