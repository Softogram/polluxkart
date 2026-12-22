package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Filters.Option;
import com.polluxkart.catalog.internal.ListSummary;
import com.polluxkart.catalog.internal.ProductCard;
import com.polluxkart.catalog.internal.ProductLists;
import com.polluxkart.catalog.internal.ProductLists.Found;
import com.polluxkart.catalog.internal.SpecField;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.Tidy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.propertyeditors.CustomCollectionEditor;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The lists of products for shoppers. */
@RestController
class ProductListController {

  private final ProductLists lists;

  ProductListController(ProductLists lists) {
    this.lists = lists;
  }

  /** Otherwise Spring cuts a single "finish:Black, matte" in two at its comma. */
  @InitBinder
  void takeEachValueWhole(WebDataBinder request) {
    request.registerCustomEditor(List.class, new CustomCollectionEditor(List.class));
  }

  /** Everything on sale. The front page shows the newest. */
  @GetMapping("/api/v1/products")
  View readProducts(@Valid ListRequest list) {
    return View.of(
        lists.ofTheWholeShop(list.filters(), list.sort(), list.page(), list.size()), list);
  }

  @GetMapping("/api/v1/categories/{slug}/products")
  View readProductsOfCategory(@PathVariable String slug, @Valid ListRequest list) {
    return View.of(
        lists.ofCategory(slug, list.filters(), list.sort(), list.page(), list.size()), list);
  }

  @GetMapping("/api/v1/brands/{slug}/products")
  View readProductsOfBrand(@PathVariable String slug, @Valid ListRequest list) {
    return View.of(
        lists.ofBrand(slug, list.filters(), list.sort(), list.page(), list.size()), list);
  }

  @GetMapping("/api/v1/search")
  Search searchProducts(@Valid SearchRequest search, @Valid ListRequest list) {
    var searched =
        lists.search(search.q(), list.filters(), list.sort(), list.page(), list.size());
    return new Search(searched.correctedTo(), View.of(searched.found(), list));
  }

  /** @param q what somebody typed */
  record SearchRequest(@NotBlank @Size(max = 100) String q) {

    SearchRequest {
      q = Tidy.text(q);
    }
  }

  /** @param correctedTo what we looked for instead, because nothing fits what was typed */
  record Search(@Nullable String correctedTo, View list) {}

  /** @param totalItems how many products fit the filters, on all pages */
  record View(
      List<Card> items, int page, int size, long totalItems, int totalPages, FiltersView filters) {

    private static View of(Found found, ListRequest list) {
      long total = found.summary().products();
      return new View(
          found.products().stream()
              .map(card -> Card.of(card, found.files().get(card.picture())))
              .toList(),
          list.page(),
          list.size(),
          total,
          Math.toIntExact(Math.ceilDiv(total, list.size())),
          FiltersView.of(found));
    }
  }

  /**
   * @param id of the product, what a wishlist knows it by
   * @param slug the last part of its web address
   * @param category the one that it stands in, and not the one around that. Products of one can be compared
   * @param countryOfOrigin two letters, such as IN
   * @param pricePaise the lowest price of the versions that fit the filters
   * @param severalPrices whether another of those versions costs more
   * @param onlyVersion the id of the version when exactly one fits, which the card can add to a cart. Null when
   *     several do
   * @param discountPercent how much less than the MRP that is, rounded down
   */
  record Card(
      UUID id,
      String slug,
      String name,
      String brand,
      CardCategory category,
      String countryOfOrigin,
      CardPicture picture,
      long pricePaise,
      boolean severalPrices,
      @Nullable UUID onlyVersion,
      long mrpPaise,
      int discountPercent) {

    static Card of(ProductCard card, List<Picture.File> files) {
      return new Card(
          card.id(),
          card.slug(),
          card.name(),
          card.brand(),
          new CardCategory(card.category().slug(), card.category().name()),
          card.country(),
          new CardPicture(files, card.alt()),
          card.price().amount().paise(),
          card.severalPrices(),
          card.onlyVersion(),
          card.price().mrp().paise(),
          card.price().discountPercent());
    }
  }

  /** @param slug the last part of its web address */
  record CardCategory(String slug, String name) {}

  /** @param files the same picture in several sizes, the smallest first */
  record CardPicture(List<Picture.File> files, String alt) {}

  /**
   * What a shopper can choose from here. A choice says how many products have it and fit all the other
   * filters. One that leads to nothing is here only when it is chosen.
   *
   * @param price null when nothing fits the other filters
   */
  record FiltersView(
      @Nullable PriceRange price,
      List<Named> brands,
      List<Named> categories,
      List<Choice> countries,
      List<Spec> specs) {

    private static FiltersView of(Found found) {
      return new FiltersView(
          PriceRange.of(found.summary()),
          found.brands().stream().map(Named::of).toList(),
          found.categories().stream().map(Named::of).toList(),
          found.countries().stream().map(Choice::of).toList(),
          found.specs().stream().map(Spec::of).toList());
    }
  }

  /** The lowest and the highest price among what fits the other filters. */
  record PriceRange(long lowestPaise, long highestPaise) {

    private static @Nullable PriceRange of(ListSummary summary) {
      return summary.lowest() == null
          ? null
          : new PriceRange(summary.lowest(), summary.highest());
    }
  }

  /** @param slug the value for the filter */
  record Named(String slug, String name, long products) {

    private static Named of(Option option) {
      return new Named(option.value(), option.name(), option.products());
    }
  }

  /** @param value the value for the filter, such as IN for a country */
  record Choice(String value, long products) {

    private static Choice of(Option option) {
      return new Choice(option.value(), option.products());
    }
  }

  /**
   * @param key stands before the value in the filter, such as "colour" in "colour:Blue"
   * @param choices the values are "true" and "false" for a question of yes or no
   */
  record Spec(
      String key,
      String label,
      SpecField.Kind kind,
      @Nullable String unit,
      List<Choice> choices) {

    private static Spec of(ProductLists.Spec spec) {
      var field = spec.field();
      return new Spec(
          field.key(),
          field.content().label(),
          field.kind(),
          field.content().unit(),
          spec.options().stream().map(Choice::of).toList());
    }
  }
}
