package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Category;
import com.polluxkart.catalog.internal.CategoryAdmin;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The categories for the menu of the shop. */
@RestController
class CategoryController {

  private final CategoryAdmin categories;

  CategoryController(CategoryAdmin categories) {
    this.categories = categories;
  }

  @GetMapping("/api/v1/categories")
  ListView readCategories() {
    List<Category> all = categories.shown();
    return new ListView(
        inside(null, all)
            .map(top -> View.of(top, inside(top.id(), all).map(Inside::of).toList()))
            .toList());
  }

  private static Stream<Category> inside(@Nullable UUID parent, List<Category> all) {
    return all.stream().filter(category -> Objects.equals(category.content().parent(), parent));
  }

  record ListView(List<View> items) {}

  /** @param inside the categories that stand in this one */
  record View(String slug, String name, List<Inside> inside) {

    private static View of(Category category, List<Inside> inside) {
      return new View(category.slug(), category.content().name(), inside);
    }
  }

  record Inside(String slug, String name) {

    private static Inside of(Category category) {
      return new Inside(category.slug(), category.content().name());
    }
  }
}
