package com.polluxkart.catalog.internal;

import com.polluxkart.media.api.MediaApi;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Gives products and categories their pictures, which the media service keeps. It is asked while no transaction
 * is open, and that is safe, because a picture is never deleted.
 */
@Service
public class Illustrate {

  private final ProductAdmin products;
  private final CategoryAdmin categories;
  private final MediaApi media;

  Illustrate(ProductAdmin products, CategoryAdmin categories, MediaApi media) {
    this.products = products;
    this.categories = categories;
    this.media = media;
  }

  /** Its icon and its picture, in place of those before. Only a category at the top has them. */
  public void category(UserId admin, UUID id, long version, Category.Look look) {
    if (look.picture() != null && media.picturesWith(List.of(look.picture())).isEmpty()) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_PICTURE_UNKNOWN, "media knows no picture " + look.picture());
    }
    categories.changeLook(admin, id, version, look);
  }

  /** The pictures of these categories, by the id of the picture, with one question. */
  public Map<UUID, Picture> picturesOf(Collection<Category> shown) {
    return media
        .picturesWith(
            shown.stream().map(category -> category.look().picture()).filter(Objects::nonNull).toList())
        .stream()
        .collect(Collectors.toMap(Picture::id, Function.identity()));
  }

  /** In place of all pictures that the product had before. The first one stands in lists. */
  public void product(UserId admin, UUID id, long version, List<ProductPicture> pictures) {
    if (picturesOf(pictures).size() != pictures.size()) {
      throw new ServiceException(
          CatalogErrorCode.PRODUCT_PICTURES_WRONG, "a picture is unknown or twice in the list");
    }
    products.illustrate(admin, id, version, pictures);
  }

  /** The files of the pictures on these cards, by the id of the picture. */
  public Map<UUID, List<Picture.File>> filesOf(List<ProductCard> cards) {
    return media.picturesWith(cards.stream().map(ProductCard::picture).toList()).stream()
        .collect(Collectors.toMap(Picture::id, Picture::files));
  }

  /** The files of these pictures, by the id of the picture, with one question. */
  public Map<UUID, List<Picture.File>> filesWith(Collection<@Nullable UUID> pictures) {
    List<UUID> asked = pictures.stream().filter(Objects::nonNull).distinct().toList();
    if (asked.isEmpty()) {
      return Map.of();
    }
    return media.picturesWith(asked).stream().collect(Collectors.toMap(Picture::id, Picture::files));
  }

  /** By the id of the picture. */
  public Map<UUID, Picture> picturesOf(List<ProductPicture> pictures) {
    return media.picturesWith(pictures.stream().map(ProductPicture::picture).toList()).stream()
        .collect(Collectors.toMap(Picture::id, Function.identity()));
  }
}
