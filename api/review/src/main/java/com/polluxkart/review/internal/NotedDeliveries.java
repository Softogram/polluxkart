package com.polluxkart.review.internal;

import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.catalog.api.VersionOf;
import com.polluxkart.order.api.DeliveredLine;
import com.polluxkart.order.api.DeliveredLinesApi;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.review.internal.persistence.PurchaseBook;
import com.polluxkart.review.internal.persistence.PurchaseBook.Purchase;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Notes what a shopper received when order marks an order delivered, so they may review it. Order says what the order
 * held, and only for an order that reached its shopper, so a made-up event teaches review nothing. The same delivery
 * told twice is written once.
 */
@Component
class NotedDeliveries {

  private final DeliveredLinesApi orders;
  private final CatalogApi catalog;
  private final PurchaseBook purchases;
  private final TransactionTemplate transaction;

  NotedDeliveries(
      DeliveredLinesApi orders,
      CatalogApi catalog,
      PurchaseBook purchases,
      PlatformTransactionManager transactions) {
    this.orders = orders;
    this.catalog = catalog;
    this.purchases = purchases;
    this.transaction = new TransactionTemplate(transactions);
  }

  /** It asks order and catalog first, outside any transaction, as every call to another service. */
  @ApplicationModuleListener(id = "review.note_delivery", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderDelivered event) {
    List<DeliveredLine> lines = orders.linesOf(event.order());
    if (lines.isEmpty()) {
      return;
    }
    // An order holds at most 50 lines, and catalog answers for 100 at once.
    Map<SkuId, ProductId> products =
        catalog.productsOf(lines.stream().map(DeliveredLine::sku).toList()).stream()
            .collect(Collectors.toMap(VersionOf::sku, VersionOf::product));
    transaction.executeWithoutResult(
        status ->
            lines.stream()
                // Catalog never deletes a product that was on sale, so every line has one.
                .filter(line -> products.containsKey(line.sku()))
                .forEach(
                    line ->
                        purchases.add(
                            new Purchase(
                                event.order().value(),
                                line.sku().value(),
                                line.shopper().value(),
                                products.get(line.sku()).value(),
                                line.version(),
                                line.deliveredAt()))));
  }
}
