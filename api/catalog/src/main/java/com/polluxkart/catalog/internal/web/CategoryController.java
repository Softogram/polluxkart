package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Category;
import com.polluxkart.catalog.internal.CategoryAdmin;
import com.polluxkart.catalog.internal.CategoryIcon;
import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.media.api.Picture;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The categories for the menu, the header, the footer and the tiles of the front page. One query in the catalog
 * and one question to media, however many categories there are.
 */
@RestController
class CategoryController {

  private final CategoryAdmin categories;
  private final Illustrate illustrate;

  CategoryController(CategoryAdmin categories, Illustrate illustrate) {
    this.categories = categories;
    this.illustrate = illustrate;
  }

  @GetMapping("/api/v1/categories")
  ListView readCategories() {
    List<Category.Shown> all = categories.shown();
    Map<UUID, Picture> pictures =
        illustrate.picturesOf(all.stream().map(Category.Shown::category).toList());
    return new ListView(
        inside(null, all)
            .map(top -> View.of(top, pictures, inside(top.category().id(), all).map(Inside::of).toList()))
            .toList());
  }

  private static Stream<Category.Shown> inside(@Nullable UUID parent, List<Category.Shown> all) {
    return all.stream()
        .filter(shown -> Objects.equals(shown.category().content().parent(), parent));
  }

  record ListView(List<View> items) {}

  /**
   * @param icon what its icon shows. The tile shows it only without a picture, and a parcel without either
   * @param picture shown whole. The name beside it says what it shows
   * @param products on sale in it and in those inside it, each once
   * @param inside the categories that stand in this one
   */
  record View(
      String slug,
      String name,
      @Nullable CategoryIcon icon,
      @Nullable PictureView picture,
      long products,
      List<Inside> inside) {

    private static View of(Category.Shown shown, Map<UUID, Picture> pictures, List<Inside> inside) {
      Category category = shown.category();
      Picture picture =
          category.look().picture() == null ? null : pictures.get(category.look().picture());
      return new View(
          category.slug(),
          category.content().name(),
          category.look().icon(),
          picture == null ? null : new PictureView(picture.files()),
          shown.products(),
          inside);
    }
  }

  /** @param files the same picture in several sizes, the smallest first */
  record PictureView(List<Picture.File> files) {}

  /** @param products on sale in it */
  record Inside(String slug, String name, long products) {

    private static Inside of(Category.Shown shown) {
      return new Inside(
          shown.category().slug(), shown.category().content().name(), shown.products());
    }
  }
}
