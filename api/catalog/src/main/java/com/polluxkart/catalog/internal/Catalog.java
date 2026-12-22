package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.catalog.internal.persistence.ShownVersions;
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
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** What other services may ask catalog, handed to the part of catalog that knows the answer. */
@Service
class Catalog implements CatalogApi {

  private final ShownVersions shown;
  private final MediaApi media;
  private final TransactionTemplate sameMoment;

  Catalog(ShownVersions shown, MediaApi media, PlatformTransactionManager transactions) {
    this.shown = shown;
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
    Map<UUID, Picture> pictures =
        media
            .picturesWith(
                found.versions().stream()
                    .map(ShownVersion::picture)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList())
            .stream()
            .collect(Collectors.toMap(Picture::id, Function.identity()));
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
        pictureOf(version, pictures),
        version.hsnCode(),
        version.gstRateBps());
  }

  private static @Nullable CatalogPicture pictureOf(
      ShownVersion version, Map<UUID, Picture> pictures) {
    Picture picture = version.picture() == null ? null : pictures.get(version.picture());
    if (picture == null || version.alt() == null) {
      return null;
    }
    return new CatalogPicture(
        picture.files().stream()
            .map(file -> new CatalogPicture.File(file.address(), file.width(), file.height()))
            .toList(),
        version.alt());
  }
}
