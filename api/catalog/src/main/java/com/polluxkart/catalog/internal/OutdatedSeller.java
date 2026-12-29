package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.api.SellerOutdated;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * The seller details of every page changed (#171). The website keeps them under the tag {@code seller}, so it hears
 * that tag, the way every other news reaches it.
 */
@Component
class OutdatedSeller {

  /** What the website keeps the seller's details under. */
  static final String TAG = "seller";

  private final ApplicationEventPublisher events;

  OutdatedSeller(ApplicationEventPublisher events) {
    this.events = events;
  }

  /** In a transaction of its own, so the news is kept until the website heard it. */
  @ApplicationModuleListener(id = "catalog.seller_outdated")
  void on(SellerOutdated event) {
    events.publishEvent(new WebsiteOutdated(Set.of(TAG)));
  }
}
