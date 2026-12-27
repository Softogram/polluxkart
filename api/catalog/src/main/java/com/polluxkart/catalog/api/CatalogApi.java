package com.polluxkart.catalog.api;

import com.polluxkart.shared.SkuId;
import java.util.List;

/** What other services may ask catalog. */
public interface CatalogApi {

  /** The most versions of one question. */
  int MOST_VERSIONS = 100;

  /**
   * What a shopper sees of these versions now, such as in a cart: each once, in the order asked, with the same
   * few queries however many. A version that catalog does not know is left out. Today's price, always, because
   * nothing else may be charged.
   *
   * @param skus at most {@link #MOST_VERSIONS}
   */
  List<CatalogVersion> versions(List<SkuId> skus);

  /** The most products of one question. */
  int MOST_PRODUCTS = 100;

  /**
   * What a shopper sees of these products now, such as in a wishlist: each once, in the order asked, with the same
   * few queries however many. A product that catalog does not know is left out. Today's prices, always.
   *
   * @param products at most {@link #MOST_PRODUCTS}
   */
  List<CatalogProduct> products(List<ProductId> products);

  /**
   * Which product each of these versions belongs to, also when it is not on sale any more, such as for what an order
   * held (#160). Each once, with one query. A version that catalog does not know is left out.
   *
   * @param skus at most {@link #MOST_VERSIONS}
   */
  List<VersionOf> productsOf(List<SkuId> skus);
}
