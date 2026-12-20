package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.persistence.Offers;
import com.polluxkart.catalog.internal.persistence.Offers.Scope;
import com.polluxkart.catalog.internal.persistence.Products;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.catalog.internal.persistence.Specs;
import com.polluxkart.catalog.internal.persistence.Specs.Known;
import com.polluxkart.shared.ServiceException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A few products side by side, for a shopper who cannot decide yet. */
@Service
public class Comparison {

  private static final Filters NONE = new Filters(Map.of(), null, null);

  private final Products products;
  private final Offers offers;
  private final SpecFields fields;
  private final Specs specs;

  Comparison(Products products, Offers offers, SpecFields fields, Specs specs) {
    this.products = products;
    this.offers = offers;
    this.fields = fields;
    this.specs = specs;
  }

  public record Shown(List<ProductCard> products, List<Row> rows) {}

  /**
   * One thing to compare them by.
   *
   * @param values of each product, in the order of the products. Nothing when nobody has said it, and several
   *     for what its versions differ in
   */
  public record Row(SpecField field, List<List<String>> values) {}

  /**
   * Leaves out what is not on sale. The same few queries, however many there are, and they all see the shop
   * at the same moment.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Shown of(List<String> slugs) {
    List<Product> found = products.findShown(slugs);
    if (found.isEmpty()) {
      return new Shown(List.of(), List.of());
    }
    List<UUID> ids = found.stream().map(Product::id).toList();
    List<Known> known = specs.ofEach(ids);
    return new Shown(
        offers.page(Scope.ofSearch(ids), NONE, null, ids.size(), 0),
        fields.of(categoryOf(found)).stream()
            .filter(field -> field.content().comparable())
            .map(field -> new Row(field, ids.stream().map(id -> said(known, id, field)).toList()))
            .toList());
  }

  private static UUID categoryOf(List<Product> products) {
    List<UUID> categories =
        products.stream().map(product -> product.content().category()).distinct().toList();
    if (categories.size() > 1) {
      throw new ServiceException(
          CatalogErrorCode.PRODUCTS_NOT_COMPARABLE, "they stand in " + categories.size() + " categories");
    }
    return categories.getFirst();
  }

  /** Several values are choices from the list of the field, and stand in its order. */
  private static List<String> said(List<Known> known, UUID product, SpecField field) {
    return known.stream()
        .filter(one -> one.product().equals(product) && one.value().field().equals(field.id()))
        .map(one -> one.value().inWords())
        .sorted(Comparator.comparing(field.content().choices()::indexOf))
        .toList();
  }
}
