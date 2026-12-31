package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.catalog.internal.Product;
import com.polluxkart.catalog.internal.ProductAdmin;
import com.polluxkart.catalog.internal.ProductAdmin.Missing;
import com.polluxkart.catalog.internal.ProductAdmin.Whole;
import com.polluxkart.catalog.internal.ProductPicture;
import com.polluxkart.catalog.internal.ProductSearch;
import com.polluxkart.catalog.internal.ProductSummary;
import com.polluxkart.catalog.internal.Sku;
import com.polluxkart.catalog.internal.SpecValue;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins enter what the shop sells. Each change says which version of the product the admin saw, so
 * that nobody overwrites what they have not read.
 */
@RestController
@RequestMapping("/api/v1/admin/catalog/products")
class ProductAdminController {

  private final ProductAdmin products;
  private final Illustrate illustrate;

  ProductAdminController(ProductAdmin products, Illustrate illustrate) {
    this.products = products;
    this.illustrate = illustrate;
  }

  @GetMapping
  ListView searchProductsAsAdmin(
      @RequestParam(required = false) @Nullable String text,
      @RequestParam(required = false) Product.@Nullable Status status,
      @RequestParam(required = false) @Nullable UUID category,
      @RequestParam(required = false) @Nullable UUID brand,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    var found =
        products.search(new ProductSearch(Tidy.text(text), status, category, brand), page, size);
    var files = illustrate.filesWith(found.items().stream().map(ProductSummary::picture).toList());
    return new ListView(
        found.items().stream().map(item -> Item.of(item, files)).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  @GetMapping("/{id}")
  View readProductAsAdmin(@PathVariable UUID id) {
    Whole whole = products.read(id);
    return View.of(whole, illustrate.picturesOf(whole.pictures()));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addProduct(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Form form) {
    return new Added(products.add(admin, form.content()));
  }

  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeProduct(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    products.change(admin, id, version, form.content());
  }

  @PutMapping("/{id}/specifications")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void describeProduct(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody SpecForm form) {
    products.describe(
        admin, id, version, form.items().stream().map(SpecItem::value).toList());
  }

  @PutMapping("/{id}/pictures")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void illustrateProduct(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody PicturesForm form) {
    illustrate.product(
        admin, id, version, form.items().stream().map(PictureItem::content).toList());
  }

  @PostMapping("/{id}/skus")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void addSku(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody SkuForm form) {
    products.addSku(admin, id, version, form.content());
  }

  @PutMapping("/{id}/skus/{sku}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeSku(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @PathVariable UUID sku,
      @RequestParam long version,
      @Valid @RequestBody SkuForm form) {
    products.changeSku(admin, id, version, sku, form.content());
  }

  @DeleteMapping("/{id}/skus/{sku}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteSku(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @PathVariable UUID sku,
      @RequestParam long version) {
    products.deleteSku(admin, id, version, sku);
  }

  @PostMapping("/{id}/publish")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void publishProduct(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @RequestParam long version) {
    products.publish(admin, id, version);
  }

  @PostMapping("/{id}/archive")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void archiveProduct(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @RequestParam long version) {
    products.archive(admin, id, version);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteProduct(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @RequestParam long version) {
    products.delete(admin, id, version);
  }

  record ListView(List<Item> items, int page, int size, long totalItems, int totalPages) {}

  /**
   * One line of the list.
   *
   * @param category the name of its category, as {@code brand} for the brand
   * @param versions how many of its versions are sold
   * @param lowestPricePaise of those, or null when there is none
   * @param picture the first of its pictures, which stands in lists, or null when it has none
   */
  record Item(
      UUID id,
      String name,
      Product.Status status,
      String category,
      String brand,
      int versions,
      @Nullable Long lowestPricePaise,
      @Nullable Thumbnail picture) {

    private static Item of(ProductSummary line, Map<UUID, List<Picture.File>> files) {
      return new Item(
          line.id(),
          line.name(),
          line.status(),
          line.category(),
          line.brand(),
          line.versions(),
          line.lowestPricePaise(),
          Thumbnail.of(line.picture(), files));
    }
  }

  /**
   * A picture that stands beside a name in a list of admins. The name says what it shows, so it needs no words
   * of its own. The list of the versions on sale has it too.
   *
   * @param files the same picture in several sizes, the smallest first
   */
  record Thumbnail(List<Picture.File> files) {

    /** Null for no picture, and for one that media does not know, which never happens: a picture stays. */
    static @Nullable Thumbnail of(@Nullable UUID picture, Map<UUID, List<Picture.File>> files) {
      List<Picture.File> found = picture == null ? null : files.get(picture);
      return found == null ? null : new Thumbnail(found);
    }
  }

  record Added(UUID id) {}

  /**
   * @param version to send back with the next change
   * @param wasShown whether shoppers have ever seen it. Then nothing of it can be deleted
   * @param missing what it needs before shoppers may see it
   */
  record View(
      UUID id,
      String slug,
      Product.Status status,
      long version,
      boolean wasShown,
      List<Missing> missing,
      String name,
      UUID category,
      UUID brand,
      @Nullable String modelNumber,
      @Nullable String description,
      @Nullable Integer warrantyMonths,
      @Nullable String hsnCode,
      @Nullable Integer gstRateBps,
      @Nullable String countryOfOrigin,
      @Nullable String maker,
      int pieces,
      List<SpecView> specifications,
      List<SkuView> skus,
      List<PictureView> pictures) {

    private static View of(Whole whole, Map<UUID, Picture> pictures) {
      Product product = whole.product();
      var content = product.content();
      return new View(
          product.id(),
          product.slug(),
          product.status(),
          product.version(),
          product.publishedAt() != null,
          whole.missing(),
          content.name(),
          content.category(),
          content.brand(),
          content.modelNumber(),
          content.description(),
          content.warrantyMonths(),
          content.hsnCode(),
          content.gstRateBps(),
          content.countryOfOrigin(),
          content.maker(),
          content.pieces(),
          whole.specs().stream().map(SpecView::of).toList(),
          whole.skus().stream().map(SkuView::of).toList(),
          whole.pictures().stream()
              .map(shown -> PictureView.of(shown, pictures.get(shown.picture()).files()))
              .toList());
    }
  }

  /** Exactly one of the last three is there, as the kind of the field asks. */
  record SpecView(
      UUID field, @Nullable String text, @Nullable BigDecimal number, @Nullable Boolean yesNo) {

    private static SpecView of(SpecValue value) {
      var number = value.number() == null ? null : value.number().stripTrailingZeros();
      return new SpecView(value.field(), value.text(), number, value.yesNo());
    }
  }

  /** @param options the choice for each field that makes versions, by the id of the field */
  record SkuView(
      UUID id,
      String code,
      long mrpPaise,
      long pricePaise,
      @Nullable Integer weightGrams,
      boolean active,
      Map<UUID, String> options) {

    private static SkuView of(Sku sku) {
      var content = sku.content();
      return new SkuView(
          sku.id(),
          content.code(),
          content.mrp().paise(),
          content.price().paise(),
          content.weightGrams(),
          content.active(),
          content.options());
    }
  }

  /**
   * @param files the same picture in several sizes, the smallest first
   * @param field when it shows only some versions, what they have in common, such as the colour
   * @param value the choice of those versions, such as "Blue"
   */
  record PictureView(
      UUID picture,
      List<Picture.File> files,
      String alt,
      @Nullable UUID field,
      @Nullable String value) {

    private static PictureView of(ProductPicture picture, List<Picture.File> files) {
      return new PictureView(
          picture.picture(), files, picture.alt(), picture.field(), picture.value());
    }
  }

  /** @param pieces in one box. One, when it is not said */
  record Form(
      @NotNull @Size(max = 120) String name,
      @NotNull UUID category,
      @NotNull UUID brand,
      @Nullable @Size(max = 60) String modelNumber,
      @Nullable @Size(max = 10_000) String description,
      @Nullable @Min(1) @Max(240) Integer warrantyMonths,
      @Nullable @Pattern(regexp = "([0-9]{2}){2,4}") String hsnCode,
      @Nullable @Min(0) @Max(4000) Integer gstRateBps,
      @Nullable @CountryCode String countryOfOrigin,
      @Nullable @Size(max = 300) String maker,
      @Nullable @Min(1) @Max(1000) Integer pieces) {

    Form {
      name = Tidy.text(name);
      modelNumber = Tidy.text(modelNumber);
      // Its line breaks have a meaning.
      description = description == null || description.isBlank() ? null : description.strip();
      hsnCode = Tidy.digits(hsnCode);
      countryOfOrigin = Tidy.text(countryOfOrigin);
      maker = Tidy.text(maker);
    }

    private Product.Content content() {
      return new Product.Content(
          name,
          category,
          brand,
          modelNumber,
          description,
          warrantyMonths,
          hsnCode,
          gstRateBps,
          countryOfOrigin,
          maker,
          pieces == null ? 1 : pieces);
    }
  }

  /** @param items all that is known. What is not here is not known any more */
  record SpecForm(@NotNull @Size(max = 100) List<@NotNull @Valid SpecItem> items) {}

  record SpecItem(
      @NotNull UUID field,
      @Nullable @Size(max = 200) String text,
      @Nullable @Digits(integer = 9, fraction = 3) BigDecimal number,
      @Nullable Boolean yesNo) {

    SpecItem {
      text = Tidy.text(text);
    }

    private SpecValue value() {
      return new SpecValue(field, text, number, yesNo);
    }
  }

  /** @param items all pictures in their order. The first one stands in lists */
  record PicturesForm(@NotNull @Size(max = 12) List<@NotNull @Valid PictureItem> items) {}

  /** @param value must be there exactly when {@code field} is */
  record PictureItem(
      @NotNull UUID picture,
      @NotNull @Size(max = 200) String alt,
      @Nullable UUID field,
      @Nullable @Size(max = 60) String value) {

    PictureItem {
      alt = Tidy.text(alt);
    }

    private ProductPicture content() {
      return new ProductPicture(picture, alt, field, value);
    }
  }

  /** @param code the number of the article, with capital letters */
  record SkuForm(
      @NotNull
          @Size(max = 40)
          @Pattern(regexp = "[A-Z0-9]+([-_./][A-Z0-9]+)*")
          String code,
      @NotNull @Min(1) @Max(1_000_000_000) Long mrpPaise,
      @NotNull @Min(1) @Max(1_000_000_000) Long pricePaise,
      @Nullable @Min(1) @Max(100_000) Integer weightGrams,
      boolean active,
      @NotNull @Size(max = 10) Map<@NotNull UUID, @NotNull String> options) {

    SkuForm {
      code = Tidy.text(code);
      code = code == null ? null : code.toUpperCase(Locale.ROOT);
    }

    private Sku.Content content() {
      return new Sku.Content(
          code, new Money(mrpPaise), new Money(pricePaise), weightGrams, active, options);
    }
  }
}
