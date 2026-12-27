package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.catalog.api.VersionOf;
import com.polluxkart.catalog.internal.persistence.ShownProducts;
import com.polluxkart.catalog.internal.persistence.ShownVersions;
import com.polluxkart.catalog.internal.persistence.VersionOwners;
import com.polluxkart.media.api.MediaApi;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** What other services may ask catalog, handed to the part of catalog that knows the answer. */
@Service
class Catalog implements CatalogApi {

  private final ShownVersions shown;
  private final ShownProducts products;
  private final VersionOwners owners;
  private final MediaApi media;
  private final TransactionTemplate sameMoment;

  Catalog(
      ShownVersions shown,
      ShownProducts products,
      VersionOwners owners,
      MediaApi media,
      PlatformTransactionManager transactions) {
    this.shown = shown;
    this.products = products;
    this.owners = owners;
    this.media = media;
    this.sameMoment = new TransactionTemplate(transactions);
    // Both queries see the shop at the same moment, so an admin who saves meanwhile leaves no version half old.
    sameMoment.setReadOnly(true);
    sameMoment.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  /** Two queries, and one question to media after them, when no transaction is open any more. */
  @Override
  public List<CatalogVersion> versions(List<SkuId> skus) {
    if (skus.size() > MOST_VERSIONS) {
      throw new IllegalArgumentException("at most " + MOST_VERSIONS + " versions at once");
    }
    List<UUID> ids = skus.stream().map(SkuId::value).distinct().toList();
    if (ids.isEmpty()) {
      return List.of();
    }
    Found found =
        Objects.requireNonNull(
            sameMoment.execute(status -> new Found(shown.of(ids), shown.choicesOf(ids))));
    Map<UUID, Picture> pictures = picturesOf(found.versions().stream().map(ShownVersion::picture));
    Map<UUID, List<ShownVersion.Choice>> choices =
        found.choices().stream()
            .collect(
                Collectors.groupingBy(
                    ShownVersion.Choice::sku, LinkedHashMap::new, Collectors.toList()));
    return found.versions().stream()
        .map(version -> of(version, choices.getOrDefault(version.id(), List.of()), pictures))
        .toList();
  }

  private record Found(List<ShownVersion> versions, List<ShownVersion.Choice> choices) {}

  @Override
  public List<VersionOf> productsOf(List<SkuId> skus) {
    if (skus.size() > MOST_VERSIONS) {
      throw new IllegalArgumentException("at most " + MOST_VERSIONS + " versions at once");
    }
    List<UUID> ids = skus.stream().map(SkuId::value).distinct().toList();
    if (ids.isEmpty()) {
      return List.of();
    }
    return owners.of(ids).stream()
        .map(owner -> new VersionOf(new SkuId(owner.sku()), new ProductId(owner.product())))
        .toList();
  }

  /** One query, and one question to media after it, so no transaction is needed. */
  @Override
  public List<CatalogProduct> products(List<ProductId> asked) {
    if (asked.size() > MOST_PRODUCTS) {
      throw new IllegalArgumentException("at most " + MOST_PRODUCTS + " products at once");
    }
    List<UUID> ids = asked.stream().map(ProductId::value).distinct().toList();
    if (ids.isEmpty()) {
      return List.of();
    }
    List<ShownProduct> found = products.of(ids);
    Map<UUID, Picture> pictures = picturesOf(found.stream().map(ShownProduct::picture));
    return found.stream().map(product -> of(product, pictures)).toList();
  }

  private static CatalogProduct of(ShownProduct product, Map<UUID, Picture> pictures) {
    // An archived product may still have versions that are switched on. It has no price for shoppers.
    boolean onSale = product.onSale();
    @Nullable Money price = onSale ? new Money(Objects.requireNonNull(product.pricePaise())) : null;
    @Nullable Money mrp = onSale ? new Money(Objects.requireNonNull(product.mrpPaise())) : null;
    return new CatalogProduct(
        new ProductId(product.id()),
        onSale,
        product.slug(),
        product.name(),
        product.brand(),
        price,
        mrp,
        price == null || mrp == null ? 0 : new Price(price, mrp).discountPercent(),
        onSale && product.severalPrices(),
        onSale && product.onlyVersion() != null ? new SkuId(product.onlyVersion()) : null,
        pictureOf(product.picture(), product.alt(), pictures));
  }

  private Map<UUID, Picture> picturesOf(Stream<@Nullable UUID> ids) {
    return media.picturesWith(ids.filter(Objects::nonNull).distinct().toList()).stream()
        .collect(Collectors.toMap(Picture::id, Function.identity()));
  }

  private static CatalogVersion of(
      ShownVersion version, List<ShownVersion.Choice> choices, Map<UUID, Picture> pictures) {
    var price = new Money(version.pricePaise());
    var mrp = new Money(version.mrpPaise());
    return new CatalogVersion(
        new SkuId(version.id()),
        version.onSale(),
        version.slug(),
        version.name(),
        version.brand(),
        choices.stream().map(ShownVersion.Choice::value).collect(Collectors.joining(", ")),
        choices.stream()
            .collect(Collectors.toMap(ShownVersion.Choice::key, ShownVersion.Choice::value)),
        price,
        mrp,
        new Price(price, mrp).discountPercent(),
        pictureOf(version.picture(), version.alt(), pictures),
        version.hsnCode(),
        version.gstRateBps());
  }

  private static @Nullable CatalogPicture pictureOf(
      @Nullable UUID id, @Nullable String alt, Map<UUID, Picture> pictures) {
    Picture picture = id == null ? null : pictures.get(id);
    if (picture == null || alt == null) {
      return null;
    }
    return new CatalogPicture(
        picture.files().stream()
            .map(file -> new CatalogPicture.File(file.address(), file.width(), file.height()))
            .toList(),
        alt);
  }
}
