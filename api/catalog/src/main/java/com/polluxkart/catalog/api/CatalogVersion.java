package com.polluxkart.catalog.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One version of a product, as a shopper sees it now.
 *
 * @param onSale whether a shopper may buy it now: it is switched on, and its product is on sale
 * @param slug the last part of the address of its product
 * @param name of its product, such as "Galaxy A56"
 * @param choices what makes it different from the other versions, such as "Black, 128 GB", in the order of the
 *     fields of the category. Empty for a product with one version
 * @param options the same choices by the key of their field, such as "colour" to "Black", as the address of the
 *     version's page names them
 * @param price what a shopper pays for one, with all taxes
 * @param mrp the highest price that the law allows, which stands beside it
 * @param discountPercent how much less than the MRP the price is, rounded down
 * @param picture the first picture that shows one of its choices, or else the first picture of the product.
 *     Null only for a product without pictures, which was never on sale
 * @param hsnCode the number that GST has for this kind of product, which an invoice prints. Never null for a
 *     version on sale, because a product cannot be on sale without it
 * @param gstRateBps the GST rate of its product in hundredths of a percent, so 1800 is 18%. Never null for a
 *     version on sale, as the HSN code
 */
public record CatalogVersion(
    SkuId sku,
    boolean onSale,
    String slug,
    String name,
    String brand,
    String choices,
    Map<String, String> options,
    Money price,
    Money mrp,
    int discountPercent,
    @Nullable CatalogPicture picture,
    @Nullable String hsnCode,
    @Nullable Integer gstRateBps) {

  public CatalogVersion {
    options = Map.copyOf(options);
  }
}
