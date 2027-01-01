package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.catalog.internal.SkuOnSale;
import com.polluxkart.catalog.internal.SkusOnSale;
import com.polluxkart.media.api.Picture;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The versions of all products together, for admins. */
@RestController
@RequestMapping("/api/v1/admin/catalog/skus")
class SkuAdminController {

  private final SkusOnSale onSale;
  private final Illustrate illustrate;

  SkuAdminController(SkusOnSale onSale, Illustrate illustrate) {
    this.onSale = onSale;
    this.illustrate = illustrate;
  }

  /**
   * Every version that shoppers can buy: switched on, of a product that is on sale. In the order of their
   * ids, 100 at a time unless asked otherwise.
   */
  @GetMapping("/on-sale")
  OnSalePage listSkusOnSale(@Valid OnSaleRequest request) {
    SkusOnSale.Page page = onSale.after(request.cursor(), request.size());
    var files = illustrate.filesWith(page.items().stream().map(SkuOnSale::picture).toList());
    List<OnSale> items = page.items().stream().map(sku -> OnSale.of(sku, files)).toList();
    return new OnSalePage(items, page.isLast() ? null : items.getLast().sku());
  }

  /** @param cursor the nextCursor of the page before. Without it, the first page comes */
  record OnSaleRequest(@Nullable UUID cursor, @Nullable @Min(1) @Max(100) Integer size) {

    OnSaleRequest {
      size = size == null ? 100 : size;
    }
  }

  /** @param nextCursor null on the last page */
  record OnSalePage(List<OnSale> items, @Nullable UUID nextCursor) {}

  /**
   * @param code the number of the article on our own lists and labels
   * @param product the id of its product
   * @param productName such as "Galaxy A56"
   * @param choices such as "Black, 128 GB", empty for a product with one version
   * @param picture the first picture of its product that shows it, else the first one, as the shop shows it;
   *     null when the product has none
   */
  record OnSale(
      UUID sku,
      String code,
      UUID product,
      String productName,
      String choices,
      ProductAdminController.@Nullable Thumbnail picture) {

    private static OnSale of(SkuOnSale sku, Map<UUID, List<Picture.File>> files) {
      return new OnSale(
          sku.id(),
          sku.code(),
          sku.product(),
          sku.productName(),
          sku.choices(),
          ProductAdminController.Thumbnail.of(sku.picture(), files));
    }
  }
}
