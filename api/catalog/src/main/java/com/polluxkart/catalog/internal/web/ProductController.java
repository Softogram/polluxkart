package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Brand;
import com.polluxkart.catalog.internal.Category;
import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.catalog.internal.Price;
import com.polluxkart.catalog.internal.ProductPage;
import com.polluxkart.catalog.internal.ProductPage.Shown;
import com.polluxkart.catalog.internal.ProductPicture;
import com.polluxkart.catalog.internal.Sku;
import com.polluxkart.catalog.internal.SpecField;
import com.polluxkart.catalog.internal.SpecValue;
import com.polluxkart.media.api.Picture;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** One product for shoppers. */
@RestController
class ProductController {

  private final ProductPage page;
  private final Illustrate illustrate;

  ProductController(ProductPage page, Illustrate illustrate) {
    this.page = page;
    this.illustrate = illustrate;
  }

  @GetMapping("/api/v1/products/{slug}")
  View readProduct(@PathVariable String slug) {
    Shown shown = page.read(slug);
    return View.of(shown, illustrate.picturesOf(shown.pictures()));
  }

  /**
   * @param id what a wishlist knows it by
   * @param categories the one that it stands in comes last, after the one around it
   * @param description as an admin typed it, so it is no HTML
   * @param pieces how many a shopper gets in one box
   * @param countryOfOrigin two letters, such as IN
   * @param maker name and address of the manufacturer, or of the importer
   * @param options what its versions differ in
   * @param versions at least one, the cheapest first. Its price is the one that stands in lists
   * @param pictures at least one
   * @param specifications all that its category has, also those that nobody knows of this product
   */
  record View(
      UUID id,
      String slug,
      String name,
      Link brand,
      List<Link> categories,
      @Nullable String modelNumber,
      @Nullable String description,
      @Nullable Integer warrantyMonths,
      int pieces,
      String countryOfOrigin,
      String maker,
      List<Option> options,
      List<Version> versions,
      List<VersionPicture> pictures,
      List<Specification> specifications) {

    private static View of(Shown shown, Map<UUID, Picture> pictures) {
      var product = shown.product();
      var content = product.content();
      Map<UUID, String> keys =
          shown.fields().stream().collect(Collectors.toMap(SpecField::id, SpecField::key));
      Map<UUID, SpecValue> specs =
          shown.specs().stream().collect(Collectors.toMap(SpecValue::field, Function.identity()));
      return new View(
          product.id(),
          product.slug(),
          content.name(),
          Link.to(shown.brand()),
          shown.categories().stream().map(Link::to).toList(),
          content.modelNumber(),
          content.description(),
          content.warrantyMonths(),
          content.pieces(),
          content.countryOfOrigin(),
          content.maker(),
          shown.fields().stream()
              .map(field -> Option.of(field, shown.skus()))
              .filter(option -> !option.values().isEmpty())
              .toList(),
          shown.skus().stream().map(sku -> Version.of(sku, keys)).toList(),
          shown.pictures().stream()
              .map(picture -> VersionPicture.of(picture, pictures.get(picture.picture()), keys))
              .toList(),
          shown.fields().stream()
              .filter(field -> !field.content().variant())
              .map(field -> Specification.of(field, specs.get(field.id())))
              .toList());
    }
  }

  /** @param slug the last part of its web address */
  record Link(String slug, String name) {

    private static Link to(Brand brand) {
      return new Link(brand.slug(), brand.name());
    }

    private static Link to(Category category) {
      return new Link(category.slug(), category.content().name());
    }
  }

  /**
   * @param key stands before the value in the address of a version, such as "colour" in "colour:Blue"
   * @param values those that a version on sale has, in the order that shoppers see
   */
  record Option(String key, String label, List<String> values) {

    private static Option of(SpecField field, List<Sku> skus) {
      return new Option(
          field.key(),
          field.content().label(),
          field.content().choices().stream()
              .filter(
                  choice ->
                      skus.stream()
                          .anyMatch(
                              sku -> choice.equals(sku.content().options().get(field.id()))))
              .toList());
    }
  }

  /**
   * @param id what inventory knows it by, to say whether it is in stock, and what a cart will hold
   * @param options its choice for each key. One that the category asks for only since a while ago can be missing
   * @param mrpPaise the highest price that the law allows, with all taxes
   * @param discountPercent how much less than the MRP the price is, rounded down
   */
  record Version(
      UUID id, Map<String, String> options, long pricePaise, long mrpPaise, int discountPercent) {

    private static Version of(Sku sku, Map<UUID, String> keys) {
      var content = sku.content();
      return new Version(
          sku.id(),
          content.options().entrySet().stream()
              .collect(Collectors.toMap(option -> keys.get(option.getKey()), Map.Entry::getValue)),
          content.price().paise(),
          content.mrp().paise(),
          new Price(content.price(), content.mrp()).discountPercent());
    }
  }

  /**
   * @param files the same picture in several sizes, the smallest first
   * @param preview the same picture for apps that show one beside a link
   * @param key when it shows only some versions, what they have in common, such as "colour"
   * @param value the choice of those versions, such as "Blue"
   */
  record VersionPicture(
      List<Picture.File> files,
      Picture.File preview,
      String alt,
      @Nullable String key,
      @Nullable String value) {

    private static VersionPicture of(
        ProductPicture shown, Picture picture, Map<UUID, String> keys) {
      UUID field = shown.field();
      return new VersionPicture(
          picture.files(),
          picture.preview(),
          shown.alt(),
          field == null ? null : keys.get(field),
          shown.value());
    }
  }

  /**
   * @param group the heading that it stands under, such as "Display"
   * @param value "true" or "false" for a question of yes or no. Null when nobody has said it
   */
  record Specification(
      String group,
      String label,
      SpecField.Kind kind,
      @Nullable String unit,
      @Nullable String value) {

    private static Specification of(SpecField field, @Nullable SpecValue value) {
      var content = field.content();
      return new Specification(
          content.group(),
          content.label(),
          field.kind(),
          content.unit(),
          value == null ? null : value.inWords());
    }
  }
}
