package com.polluxkart.review.internal;

import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.review.api.ReviewDataApi;
import com.polluxkart.review.api.SavedReview;
import com.polluxkart.review.internal.persistence.ReviewBook;
import com.polluxkart.shared.UserId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Review's part of a shopper's copy of their data: their reviews, with the names that catalog knows now. */
@Service
class ReviewExport implements ReviewDataApi {

  private final ReviewBook reviews;
  private final CatalogApi catalog;

  ReviewExport(ReviewBook reviews, CatalogApi catalog) {
    this.reviews = reviews;
    this.catalog = catalog;
  }

  @Override
  public List<SavedReview> reviewsOf(UserId account) {
    List<Review> kept = reviews.allOf(account.value());
    List<ProductId> ids = kept.stream().map(review -> new ProductId(review.product())).distinct().toList();
    Map<ProductId, CatalogProduct> products = new HashMap<>();
    for (int from = 0; from < ids.size(); from += CatalogApi.MOST_PRODUCTS) {
      catalog
          .products(ids.subList(from, Math.min(ids.size(), from + CatalogApi.MOST_PRODUCTS)))
          .forEach(product -> products.put(product.id(), product));
    }
    return kept.stream()
        .map(
            review -> {
              CatalogProduct product = products.get(new ProductId(review.product()));
              return new SavedReview(
                  review.product(),
                  product == null ? null : product.name(),
                  product == null ? null : product.brand(),
                  review.version(),
                  review.content().rating(),
                  review.content().title(),
                  review.content().text(),
                  review.content().shownAs(),
                  review.status(),
                  review.rejectionReason(),
                  review.writtenAt(),
                  review.changedAt(),
                  review.publishedAt());
            })
        .toList();
  }
}
