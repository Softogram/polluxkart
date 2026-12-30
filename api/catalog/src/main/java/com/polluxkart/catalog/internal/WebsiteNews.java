package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.persistence.Brands;
import com.polluxkart.catalog.internal.persistence.Categories;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Finds out which pages of the website a change touches. It is called in the transaction of the change, so
 * the news goes out exactly when the change is saved.
 */
@Component
class WebsiteNews {

  /**
   * The page of each product names its brand, its categories and their specifications. A brand can have more
   * products than fit into one report, and nobody renames it often, so this one word stands for all of them.
   */
  private static final String ALL_PRODUCTS = "products";

  private final Categories categories;
  private final Brands brands;
  private final ApplicationEventPublisher events;

  WebsiteNews(Categories categories, Brands brands, ApplicationEventPublisher events) {
    this.categories = categories;
    this.brands = brands;
    this.events = events;
  }

  /** The pages of the category and the brand that it was in change too. */
  void about(Product before, Product after) {
    Set<String> tags = new TreeSet<>(List.of("product:" + after.slug()));
    for (Product.Content content : List.of(before.content(), after.content())) {
      addCategory(tags, content.category());
      brands.find(content.brand()).ifPresent(brand -> tags.add("brand:" + brand.slug()));
    }
    publish(tags);
  }

  /**
   * Also about its specifications. Its name stands beside the filter of brands too.
   *
   * @param formerParent where it stood before
   */
  void aboutCategory(UUID category, @Nullable UUID formerParent) {
    Set<String> tags = new TreeSet<>(List.of(ALL_PRODUCTS));
    brands.slugsWith(category).forEach(slug -> tags.add("brand:" + slug));
    addCategory(tags, category);
    addCategory(tags, formerParent);
    publish(tags);
  }

  /** Its icon and picture stand in the list of categories that every page shares, under the tag "home". */
  void aboutLook(UUID category) {
    Set<String> tags = new TreeSet<>();
    addCategory(tags, category);
    publish(tags);
  }

  /** Its name stands in the lists of categories too. */
  void aboutBrand(Brand brand) {
    Set<String> tags = new TreeSet<>(List.of(ALL_PRODUCTS, "brand:" + brand.slug()));
    categories.slugsWith(brand.id()).forEach(slug -> tags.add("category:" + slug));
    publish(tags);
  }

  /** The bar above the header of every page (#438), which the website keeps under a tag of its own. */
  void aboutNewsBar() {
    events.publishEvent(new WebsiteOutdated(Set.of("news-bar")));
  }

  /** A category shows the products of those inside it too. */
  private void addCategory(Set<String> tags, @Nullable UUID id) {
    if (id == null) {
      return;
    }
    categories
        .find(id)
        .ifPresent(
            category -> {
              tags.add("category:" + category.slug());
              addCategory(tags, category.content().parent());
            });
  }

  /** The front page and the search can show everything. */
  private void publish(Set<String> tags) {
    tags.add("home");
    tags.add("search");
    events.publishEvent(new WebsiteOutdated(tags));
  }
}
