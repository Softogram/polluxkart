package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.persistence.Brands;
import com.polluxkart.catalog.internal.persistence.Categories;
import com.polluxkart.catalog.internal.persistence.ProductPictures;
import com.polluxkart.catalog.internal.persistence.Products;
import com.polluxkart.catalog.internal.persistence.Skus;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.catalog.internal.persistence.Specs;
import com.polluxkart.shared.ServiceException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Everything about one product that a shopper reads before buying it. */
@Service
public class ProductPage {

  private final Products products;
  private final Brands brands;
  private final Categories categories;
  private final SpecFields fields;
  private final Specs specs;
  private final Skus skus;
  private final ProductPictures pictures;

  ProductPage(
      Products products,
      Brands brands,
      Categories categories,
      SpecFields fields,
      Specs specs,
      Skus skus,
      ProductPictures pictures) {
    this.products = products;
    this.brands = brands;
    this.categories = categories;
    this.fields = fields;
    this.specs = specs;
    this.skus = skus;
    this.pictures = pictures;
  }

  /**
   * @param categories the one that it stands in comes last, after the one around it
   * @param fields all specifications of its category, in the order that shoppers see
   * @param skus only those on sale. The first one is the one whose price stands in lists
   */
  public record Shown(
      Product product,
      Brand brand,
      List<Category> categories,
      List<SpecField> fields,
      List<SpecValue> specs,
      List<Sku> skus,
      List<ProductPicture> pictures) {}

  /**
   * The same few queries, however many versions it has. They all see the shop at the same moment, so an
   * admin who saves something meanwhile leaves no version without its specification.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Shown read(String slug) {
    Product product =
        products
            .findShown(slug)
            .orElseThrow(
                () ->
                    new ServiceException(
                        CatalogErrorCode.PRODUCT_NOT_FOUND, slug + " is not on sale"));
    UUID id = product.id();
    UUID category = product.content().category();
    return new Shown(
        product,
        brands.find(product.content().brand()).orElseThrow(),
        pathTo(categories.find(category).orElseThrow()),
        fields.of(category),
        specs.of(id),
        skus.of(id).stream()
            .filter(sku -> sku.content().active())
            .sorted(Comparator.comparing(sku -> sku.content().price()))
            .toList(),
        pictures.of(id));
  }

  /** There are two levels, so there is at most one around it. */
  private List<Category> pathTo(Category category) {
    Optional<Category> around =
        Optional.ofNullable(category.content().parent()).flatMap(categories::find);
    return Stream.concat(around.stream(), Stream.of(category)).toList();
  }
}
