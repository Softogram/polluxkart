package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.Filters.Option;
import com.polluxkart.catalog.internal.persistence.Brands;
import com.polluxkart.catalog.internal.persistence.Categories;
import com.polluxkart.catalog.internal.persistence.Offers;
import com.polluxkart.catalog.internal.persistence.Offers.Scope;
import com.polluxkart.catalog.internal.persistence.SearchedProducts;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.media.api.MediaApi;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.ServiceException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The lists that shoppers walk through. Each takes the same few queries, however many products the shop
 * has. No transaction is open, because the media service is asked too.
 */
@Service
public class ProductLists {

  private final Offers offers;
  private final Categories categories;
  private final Brands brands;
  private final SpecFields fields;
  private final SearchedProducts searched;
  private final MediaApi media;

  ProductLists(
      Offers offers,
      Categories categories,
      Brands brands,
      SpecFields fields,
      SearchedProducts searched,
      MediaApi media) {
    this.offers = offers;
    this.categories = categories;
    this.brands = brands;
    this.fields = fields;
    this.searched = searched;
    this.media = media;
  }

  /**
   * @param products one page of them
   * @param files of the pictures, by the id of the picture
   * @param specs the specifications that the list can be filtered by, in the order that shoppers see
   */
  public record Found(
      ListSummary summary,
      List<ProductCard> products,
      Map<UUID, List<Picture.File>> files,
      List<Option> brands,
      List<Option> categories,
      List<Option> countries,
      List<Spec> specs) {}

  /** A specification, and the choices that it offers. */
  public record Spec(SpecField field, List<Option> options) {}

  /** @param correctedTo what was looked for instead, because nothing fits what somebody typed */
  public record Searched(@Nullable String correctedTo, Found found) {}

  /**
   * Products of different categories have no specification in common, so none is offered.
   *
   * @param page counts from 1
   */
  public Found ofTheWholeShop(Filters filters, @Nullable ListOrder order, int page, int size) {
    return find(Scope.ofTheWholeShop(), List.of(), filters, order, page, size);
  }

  /**
   * Also the products of the categories inside it. They have specifications of their own, so only those of
   * the category itself are offered.
   *
   * @param page counts from 1
   */
  public Found ofCategory(
      String slug, Filters filters, @Nullable ListOrder order, int page, int size) {
    UUID category =
        categories
            .findShown(slug)
            .orElseThrow(
                () ->
                    new ServiceException(
                        CatalogErrorCode.CATEGORY_NOT_FOUND, "nothing is on sale in " + slug))
            .id();
    return find(Scope.ofCategory(category), fields.of(category), filters, order, page, size);
  }

  /** @param page counts from 1 */
  public Found ofBrand(
      String slug, Filters filters, @Nullable ListOrder order, int page, int size) {
    UUID brand =
        brands
            .findShown(slug)
            .orElseThrow(
                () ->
                    new ServiceException(
                        CatalogErrorCode.BRAND_NOT_FOUND, "nothing is on sale of " + slug))
            .id();
    return find(Scope.ofBrand(brand), List.of(), filters, order, page, size);
  }

  /**
   * Looks for something similar only when nothing fits. Whoever types "nord" gets no "cord".
   *
   * @param order null for the best match first
   * @param page counts from 1
   */
  public Searched search(
      String typed, Filters filters, @Nullable ListOrder order, int page, int size) {
    List<UUID> products = searched.find(SearchText.of(typed));
    String correctedTo = null;
    if (products.isEmpty()) {
      String meant = Spelling.correct(typed, searched.knownWords());
      products = searched.find(SearchText.of(meant));
      correctedTo = products.isEmpty() ? null : meant;
    }
    return new Searched(
        correctedTo, find(Scope.ofSearch(products), List.of(), filters, order, page, size));
  }

  private Found find(
      Scope scope,
      List<SpecField> fields,
      Filters filters,
      @Nullable ListOrder order,
      int page,
      int size) {
    ListSummary summary = offers.summary(scope, filters);
    List<ProductCard> cards =
        offers.page(scope, filters, order, size, (page - 1L) * size);
    Map<String, List<Option>> options =
        offers.options(scope, filters).stream()
            // What was chosen stays, so that a shopper can take it back.
            .filter(option -> option.products() > 0 || filters.has(option))
            .collect(Collectors.groupingBy(Option::filter));
    return new Found(
        summary,
        cards,
        media.picturesWith(cards.stream().map(ProductCard::picture).toList()).stream()
            .collect(Collectors.toMap(Picture::id, Picture::files)),
        options.getOrDefault(Filters.BRAND, List.of()),
        options.getOrDefault(Filters.CATEGORY, List.of()),
        options.getOrDefault(Filters.COUNTRY, List.of()).stream()
            .sorted(Comparator.comparing(option -> Countries.BY_NAME.indexOf(option.value())))
            .toList(),
        fields.stream()
            .filter(field -> options.containsKey(Filters.SPEC + field.key()))
            .map(
                field ->
                    new Spec(
                        field,
                        options.get(Filters.SPEC + field.key()).stream()
                            .sorted(orderOf(field))
                            .toList()))
            .toList());
  }

  private static Comparator<Option> orderOf(SpecField field) {
    return switch (field.kind()) {
      case CHOICE -> Comparator.comparing(option -> field.content().choices().indexOf(option.value()));
      case NUMBER -> Comparator.comparing(option -> new BigDecimal(option.value()));
      // "true" before "false".
      case YES_NO -> Comparator.comparing(Option::value).reversed();
      case TEXT -> Comparator.comparing(Option::value);
    };
  }
}
