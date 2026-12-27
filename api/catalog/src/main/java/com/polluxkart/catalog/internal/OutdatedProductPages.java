package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.api.ProductPageOutdated;
import com.polluxkart.catalog.internal.persistence.VersionOwners;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Another service changed what the page of a product shows, such as its reviews (#160). The website keeps that page's
 * answers under the product's tag, so it hears that tag, the way every other news reaches it.
 */
@Component
class OutdatedProductPages {

  private final VersionOwners owners;
  private final ApplicationEventPublisher events;

  OutdatedProductPages(VersionOwners owners, ApplicationEventPublisher events) {
    this.owners = owners;
    this.events = events;
  }

  /** In a transaction of its own, so the news is kept until the website heard it. A product that is gone has no page. */
  @ApplicationModuleListener(id = "catalog.product_page_outdated")
  void on(ProductPageOutdated event) {
    owners
        .slugOf(event.product().value())
        .ifPresent(slug -> events.publishEvent(new WebsiteOutdated(Set.of("product:" + slug))));
  }
}
