package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.internal.Product.Status;
import com.polluxkart.catalog.internal.persistence.Brands;
import com.polluxkart.catalog.internal.persistence.Categories;
import com.polluxkart.catalog.internal.persistence.ProductPictures;
import com.polluxkart.catalog.internal.persistence.Products;
import com.polluxkart.catalog.internal.persistence.Skus;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.catalog.internal.persistence.Specs;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the shop sells. Each change names the version of the product that the admin saw. If somebody else
 * has changed it since, it is refused, so nobody overwrites what they have not read.
 */
@Service
public class ProductAdmin {

  /** What a product still needs before shoppers may see it. */
  public enum Missing {
    HSN_CODE,
    GST_RATE,
    COUNTRY_OF_ORIGIN,
    MAKER,
    /** One with a price, which is sold. */
    VERSION,
    PICTURE
  }

  /** A product with all that belongs to it. */
  public record Whole(
      Product product, List<SpecValue> specs, List<Sku> skus, List<ProductPicture> pictures) {

    public List<Missing> missing() {
      var missing = new ArrayList<Missing>();
      var content = product.content();
      if (content.hsnCode() == null) {
        missing.add(Missing.HSN_CODE);
      }
      if (content.gstRateBps() == null) {
        missing.add(Missing.GST_RATE);
      }
      if (content.countryOfOrigin() == null) {
        missing.add(Missing.COUNTRY_OF_ORIGIN);
      }
      if (content.maker() == null) {
        missing.add(Missing.MAKER);
      }
      if (skus.stream().noneMatch(sku -> sku.content().active())) {
        missing.add(Missing.VERSION);
      }
      if (pictures.isEmpty()) {
        missing.add(Missing.PICTURE);
      }
      return missing;
    }

    private boolean isOnSale() {
      return product.status() == Status.PUBLISHED;
    }

    private void mustBeComplete() {
      if (!missing().isEmpty()) {
        throw new ServiceException(
            CatalogErrorCode.PRODUCT_INCOMPLETE, "product " + product.id() + " misses " + missing());
      }
    }
  }

  private static final Differences<Product.Content> PRODUCT =
      new Differences<>(
          Map.ofEntries(
              Map.entry(AuditedField.PRODUCT_NAME, Product.Content::name),
              Map.entry(AuditedField.PRODUCT_CATEGORY, Product.Content::category),
              Map.entry(AuditedField.PRODUCT_BRAND, Product.Content::brand),
              Map.entry(AuditedField.MODEL_NUMBER, Product.Content::modelNumber),
              Map.entry(AuditedField.DESCRIPTION, Product.Content::description),
              Map.entry(AuditedField.WARRANTY_MONTHS, Product.Content::warrantyMonths),
              Map.entry(AuditedField.HSN_CODE, Product.Content::hsnCode),
              Map.entry(AuditedField.GST_RATE, Product.Content::gstRateBps),
              Map.entry(AuditedField.COUNTRY_OF_ORIGIN, Product.Content::countryOfOrigin),
              Map.entry(AuditedField.MAKER, Product.Content::maker),
              Map.entry(AuditedField.PIECES, Product.Content::pieces)));
  private static final Differences<Sku.Content> SKU =
      new Differences<>(
          Map.of(
              AuditedField.SKU_CODE, Sku.Content::code,
              AuditedField.MRP_PAISE, sku -> sku.mrp().paise(),
              AuditedField.PRICE_PAISE, sku -> sku.price().paise(),
              AuditedField.WEIGHT_GRAMS, Sku.Content::weightGrams,
              AuditedField.SKU_ACTIVE, Sku.Content::active,
              AuditedField.SKU_OPTIONS, sku -> sku.options().values().stream().sorted().toList()));

  private final Products products;
  private final Skus skus;
  private final Specs specs;
  private final ProductPictures pictures;
  private final Categories categories;
  private final SpecFields fields;
  private final Brands brands;
  private final AdminLog log;
  private final WebsiteNews news;

  ProductAdmin(
      Products products,
      Skus skus,
      Specs specs,
      ProductPictures pictures,
      Categories categories,
      SpecFields fields,
      Brands brands,
      AdminLog log,
      WebsiteNews news) {
    this.products = products;
    this.skus = skus;
    this.specs = specs;
    this.pictures = pictures;
    this.categories = categories;
    this.fields = fields;
    this.brands = brands;
    this.log = log;
    this.news = news;
  }

  /** One page of an admin's list, and how many products match in all. */
  public record Found(List<ProductSummary> items, long total) {}

  /** @param page counts from 1 */
  @Transactional(readOnly = true)
  public Found search(ProductSearch search, int page, int size) {
    return new Found(
        products.search(search, size, (page - 1L) * size), products.count(search));
  }

  /** In one transaction, so the parts fit together. */
  @Transactional(readOnly = true)
  public Whole read(UUID id) {
    return whole(products.find(id).orElseThrow(() -> noProduct(id)));
  }

  @Transactional
  public UUID add(UserId admin, Product.Content content) {
    Brand brand = mustExist(content);
    UUID id =
        products
            .add(slugOf(brand, content.name()), content)
            .orElseThrow(ProductAdmin::nameTaken);
    log.write(admin, AuditedAction.PRODUCT_ADDED, id, PRODUCT.between(null, content));
    return id;
  }

  @Transactional
  public void change(UserId admin, UUID id, long version, Product.Content content) {
    change(
        id,
        version,
        before -> {
          var old = before.product().content();
          mustExist(content);
          if (!content.category().equals(old.category()) && knowsSomething(before)) {
            throw new ServiceException(
                CatalogErrorCode.PRODUCT_CATEGORY_FIXED,
                "product " + id + " has specifications of its category");
          }
          if (before.isOnSale()) {
            // The database has this rule too, but it cannot say what is missing.
            new Whole(before.product().with(content), before.specs(), before.skus(), before.pictures())
                .mustBeComplete();
          }
          if (!products.change(id, content)) {
            throw nameTaken();
          }
          var changes = PRODUCT.between(old, content);
          if (!changes.isEmpty()) {
            log.write(admin, AuditedAction.PRODUCT_CHANGED, id, changes);
          }
        });
  }

  /** In place of all specifications that were known before. */
  @Transactional
  public void describe(UserId admin, UUID id, long version, List<SpecValue> values) {
    change(
        id,
        version,
        before -> {
          SpecRules rules = rulesFor(before.product());
          rules.check(values);
          specs.replace(id, values);
          String old = rules.inWords(before.specs());
          String now = rules.inWords(specs.of(id));
          if (!Objects.equals(old, now)) {
            log.write(
                admin,
                AuditedAction.PRODUCT_CHANGED,
                id,
                List.of(new Change(AuditedField.SPEC_VALUES, old, now)));
          }
        });
  }

  /** In place of all pictures that it had before. The media service must know all of them. */
  @Transactional
  void illustrate(UserId admin, UUID id, long version, List<ProductPicture> list) {
    change(
        id,
        version,
        before -> {
          SpecRules rules = rulesFor(before.product());
          list.forEach(rules::check);
          pictures.replace(id, list);
          if (!list.equals(before.pictures())) {
            log.write(
                admin,
                AuditedAction.PRODUCT_CHANGED,
                id,
                List.of(
                    new Change(
                        AuditedField.PICTURES,
                        rules.picturesInWords(before.pictures()),
                        rules.picturesInWords(list))));
          }
        });
  }

  @Transactional
  public void addSku(UserId admin, UUID id, long version, Sku.Content content) {
    change(
        id,
        version,
        before -> {
          mustBePossible(before, null, content);
          UUID sku = skus.add(id, content).orElseThrow(() -> codeExists(content));
          log.write(admin, AuditedAction.SKU_ADDED, sku, SKU.between(null, content));
        });
  }

  @Transactional
  public void changeSku(UserId admin, UUID id, long version, UUID sku, Sku.Content content) {
    change(
        id,
        version,
        before -> {
          Sku old = skuOf(before, sku);
          mustBePossible(before, sku, content);
          if (!skus.change(sku, content)) {
            throw codeExists(content);
          }
          var changes = SKU.between(old.content(), content);
          if (!changes.isEmpty()) {
            log.write(admin, AuditedAction.SKU_CHANGED, sku, changes);
          }
        });
  }

  /** Only before shoppers have seen the product. Afterwards an order may name it. */
  @Transactional
  public void deleteSku(UserId admin, UUID id, long version, UUID sku) {
    change(
        id,
        version,
        before -> {
          Sku old = skuOf(before, sku);
          mustBeUnseen(before.product());
          skus.delete(sku);
          log.write(admin, AuditedAction.SKU_DELETED, sku, SKU.between(old.content(), null));
        });
  }

  @Transactional
  public void publish(UserId admin, UUID id, long version) {
    move(admin, id, version, Status.PUBLISHED);
  }

  /** Shoppers do not find it any more. It can be published again. */
  @Transactional
  public void archive(UserId admin, UUID id, long version) {
    move(admin, id, version, Status.ARCHIVED);
  }

  /** Only before shoppers have seen it. Afterwards an order may name it. */
  @Transactional
  public void delete(UserId admin, UUID id, long version) {
    Product before = hold(id, version).product();
    mustBeUnseen(before);
    products.delete(id);
    log.write(
        admin, AuditedAction.PRODUCT_DELETED, id, PRODUCT.between(before.content(), null));
  }

  private void move(UserId admin, UUID id, long version, Status status) {
    change(
        id,
        version,
        before -> {
          Status old = before.product().status();
          if (status == Status.ARCHIVED && old == Status.DRAFT) {
            throw new ServiceException(
                CatalogErrorCode.PRODUCT_NOT_PUBLISHED, "product " + id + " is a draft");
          }
          if (status == Status.PUBLISHED) {
            before.mustBeComplete();
          }
          products.move(id, status);
          if (old != status) {
            log.write(
                admin,
                status == Status.PUBLISHED
                    ? AuditedAction.PRODUCT_PUBLISHED
                    : AuditedAction.PRODUCT_ARCHIVED,
                id,
                List.of());
          }
        });
  }

  /**
   * Holds the product, lets the caller change it, and looks at the result: what shoppers see must stay
   * complete, and the website hears about it. A change that changes nothing leaves no trace.
   */
  private void change(UUID id, long version, Consumer<Whole> work) {
    Whole before = hold(id, version);
    work.accept(before);
    Whole after = read(id);
    if (after.equals(before)) {
      return;
    }
    products.countChange(id);
    if (after.isOnSale()) {
      after.mustBeComplete();
    }
    if (after.isOnSale() || before.isOnSale()) {
      news.about(before.product(), after.product());
    }
  }

  private Whole hold(UUID id, long version) {
    Product product = products.findAndHold(id).orElseThrow(() -> noProduct(id));
    Versions.mustBeTheNewest(version, product.version());
    return whole(product);
  }

  private Whole whole(Product product) {
    UUID id = product.id();
    return new Whole(product, specs.of(id), skus.of(id), pictures.of(id));
  }

  /** Both must exist. Returns the brand, whose name is part of the web address. */
  private Brand mustExist(Product.Content content) {
    if (categories.findAndHold(content.category()).isEmpty()) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_NOT_FOUND, "there is no category " + content.category());
    }
    return brands
        .findAndHold(content.brand())
        .orElseThrow(
            () ->
                new ServiceException(
                    CatalogErrorCode.BRAND_NOT_FOUND, "there is no brand " + content.brand()));
  }

  /** The category is held, so its fields stay as they are until the values are saved. */
  private SpecRules rulesFor(Product product) {
    UUID category = product.content().category();
    categories.findAndHold(category);
    return new SpecRules(fields.of(category));
  }

  /** Two versions with the same choices would be the same thing with two prices. */
  private void mustBePossible(Whole product, @Nullable UUID itself, Sku.Content content) {
    if (content.price().compareTo(content.mrp()) > 0) {
      throw new ServiceException(
          CatalogErrorCode.PRICE_ABOVE_MRP, content.price() + " is above " + content.mrp());
    }
    rulesFor(product.product()).checkOptions(content.options());
    boolean exists =
        product.skus().stream()
            .anyMatch(
                sku ->
                    !sku.id().equals(itself) && sku.content().options().equals(content.options()));
    if (exists) {
      throw new ServiceException(
          CatalogErrorCode.SKU_EXISTS, "the product has a version with these choices");
    }
  }

  private static boolean knowsSomething(Whole product) {
    return !product.specs().isEmpty()
        || product.pictures().stream().anyMatch(picture -> picture.field() != null)
        || product.skus().stream().anyMatch(sku -> !sku.content().options().isEmpty());
  }

  private static void mustBeUnseen(Product product) {
    if (product.publishedAt() != null) {
      throw new ServiceException(
          CatalogErrorCode.PRODUCT_WAS_SHOWN, "an order may name product " + product.id());
    }
  }

  private static Sku skuOf(Whole product, UUID id) {
    return product.skus().stream()
        .filter(sku -> sku.id().equals(id))
        .findFirst()
        .orElseThrow(
            () ->
                new ServiceException(
                    CatalogErrorCode.SKU_NOT_FOUND,
                    "product " + product.product().id() + " has no version " + id));
  }

  private static String slugOf(Brand brand, String name) {
    boolean namesTheBrand =
        name.toLowerCase(Locale.ROOT).startsWith(brand.name().toLowerCase(Locale.ROOT));
    return Slugs.of(namesTheBrand ? name : brand.name() + " " + name);
  }

  private static ServiceException nameTaken() {
    return new ServiceException(
        CatalogErrorCode.PRODUCT_EXISTS, "the brand has this name, or a product has this slug");
  }

  private static ServiceException codeExists(Sku.Content content) {
    return new ServiceException(
        CatalogErrorCode.SKU_CODE_EXISTS, "the code " + content.code() + " is taken");
  }

  private static ServiceException noProduct(UUID id) {
    return new ServiceException(CatalogErrorCode.PRODUCT_NOT_FOUND, "there is no product " + id);
  }
}
