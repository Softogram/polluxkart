package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.internal.persistence.StockBook;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Whether shoppers can buy each version now. It says in stock or not, and never how many: a number on a page
 * must be true at the moment somebody reads it, and the law calls a false "only 2 left" a dark pattern.
 */
@Service
public class Availability {

  private final StockBook book;

  Availability(StockBook book) {
    this.book = book;
  }

  /**
   * One for each version that was asked for, once and in the order asked, with one query. A version that has
   * never had a movement has nothing, so it is out of stock. So is every new product until units are received.
   */
  public List<InStock> of(List<UUID> skus) {
    return Stock.ofEach(skus, book.stockOf(skus)).stream()
        .map(stock -> new InStock(stock.skuId(), stock.available() > 0))
        .toList();
  }

  /** @param inStock whether at least one unit is in the shop and not held for an order */
  public record InStock(UUID sku, boolean inStock) {}
}
